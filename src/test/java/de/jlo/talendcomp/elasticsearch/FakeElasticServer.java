package de.jlo.talendcomp.elasticsearch;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A small HTTP server that answers like Elasticsearch, so the components can be tested without a cluster.
 * <ul>
 * <li><code>GET /</code>: the cluster info the client checks (product header, version)</li>
 * <li><code>POST /_bulk</code>: accepts update and delete actions; a document id starting with "fail" fails
 * with a mapper_parsing_exception</li>
 * <li>every other request: status and body from {@link #setNextResponse(int, String)}, default 200 and
 * <code>{"acknowledged":true}</code></li>
 * </ul>
 * All requests are recorded.
 */
public class FakeElasticServer implements AutoCloseable {

	public static class RecordedRequest {
		public String method;
		public String path;
		public String query;
		public String contentType;
		public String authorization;
		public String body;
	}

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private final HttpServer server;
	private final List<RecordedRequest> requests = Collections.synchronizedList(new ArrayList<>());
	private volatile int nextStatus = 200;
	private volatile String nextBody = "{\"acknowledged\":true}";
	private volatile long delayMillis = 0;

	public FakeElasticServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		server.createContext("/", this::handle);
		server.start();
	}

	public int getPort() {
		return server.getAddress().getPort();
	}

	/**
	 * @return "localhost:port" for the setting Server Nodes
	 */
	public String getNode() {
		return "localhost:" + getPort();
	}

	/**
	 * @param delayMillis delay of the answers to requests other than GET /
	 */
	public void setDelay(long delayMillis) {
		this.delayMillis = delayMillis;
	}

	public void setNextResponse(int status, String body) {
		this.nextStatus = status;
		this.nextBody = body;
	}

	/**
	 * @return the requests without the info request GET /
	 */
	public List<RecordedRequest> getRequests() {
		List<RecordedRequest> list = new ArrayList<>();
		synchronized (requests) {
			for (RecordedRequest r : requests) {
				if (("GET".equals(r.method) && "/".equals(r.path)) == false) {
					list.add(r);
				}
			}
		}
		return list;
	}

	public List<RecordedRequest> getBulkRequests() {
		List<RecordedRequest> list = new ArrayList<>();
		for (RecordedRequest r : getRequests()) {
			if (r.path.endsWith("/_bulk")) {
				list.add(r);
			}
		}
		return list;
	}

	private void handle(HttpExchange exchange) throws IOException {
		RecordedRequest r = new RecordedRequest();
		r.method = exchange.getRequestMethod();
		r.path = exchange.getRequestURI().getPath();
		r.query = exchange.getRequestURI().getRawQuery();
		r.contentType = exchange.getRequestHeaders().getFirst("Content-Type");
		r.authorization = exchange.getRequestHeaders().getFirst("Authorization");
		try (InputStream in = exchange.getRequestBody()) {
			r.body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		requests.add(r);
		int status;
		String body;
		if ("GET".equals(r.method) && "/".equals(r.path)) {
			status = 200;
			body = "{\"name\":\"fake\",\"cluster_name\":\"fake\",\"cluster_uuid\":\"u1\",\"version\":{\"number\":\"7.17.29\",\"build_flavor\":\"default\",\"build_type\":\"tar\",\"build_hash\":\"abc\",\"build_date\":\"2025-01-01T00:00:00.000Z\",\"build_snapshot\":false,\"lucene_version\":\"8.11.3\",\"minimum_wire_compatibility_version\":\"6.8.0\",\"minimum_index_compatibility_version\":\"6.0.0-beta1\"},\"tagline\":\"You Know, for Search\"}";
		} else if (r.path.endsWith("/_bulk")) {
			status = 200;
			body = bulkResponse(r.body);
		} else {
			status = nextStatus;
			body = nextBody;
		}
		if (delayMillis > 0 && ("GET".equals(r.method) && "/".equals(r.path)) == false) {
			try {
				Thread.sleep(delayMillis);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		byte[] bytes = body != null ? body.getBytes(StandardCharsets.UTF_8) : new byte[0];
		exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
		exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
		exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(bytes);
		}
	}

	private static String bulkResponse(String ndjson) throws IOException {
		ObjectNode response = MAPPER.createObjectNode();
		response.put("took", 1);
		ArrayNode items = response.putArray("items");
		boolean errors = false;
		String[] lines = ndjson.split("\n");
		for (int i = 0; i < lines.length; i++) {
			if (lines[i].trim().isEmpty()) {
				continue;
			}
			JsonNode action = MAPPER.readTree(lines[i]);
			String op = action.fieldNames().next();
			JsonNode meta = action.get(op);
			if ("delete".equals(op) == false) {
				i++; // the document line
			}
			String id = meta.get("_id").asText();
			ObjectNode result = items.addObject().putObject(op);
			result.put("_index", meta.path("_index").asText());
			result.put("_type", "_doc");
			result.put("_id", id);
			if (id.startsWith("fail")) {
				errors = true;
				result.put("status", 400);
				ObjectNode error = result.putObject("error");
				error.put("type", "mapper_parsing_exception");
				error.put("reason", "failed to parse document " + id);
			} else {
				result.put("_version", 1);
				result.put("result", "delete".equals(op) ? "deleted" : "created");
				ObjectNode shards = result.putObject("_shards");
				shards.put("total", 1);
				shards.put("successful", 1);
				shards.put("failed", 0);
				result.put("_seq_no", 0);
				result.put("_primary_term", 1);
				result.put("status", "delete".equals(op) ? 200 : 201);
			}
		}
		response.put("errors", errors);
		return MAPPER.writeValueAsString(response);
	}

	@Override
	public void close() {
		server.stop(0);
	}

}
