package de.jlo.talendcomp.elasticsearch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * RequestExecuter against the {@link FakeElasticServer}.
 */
public class TestRequestExecuter {

	private FakeElasticServer server;
	private ElasticClient client;

	@Before
	public void setup() throws Exception {
		server = new FakeElasticServer();
		client = new ElasticClient();
	}

	@After
	public void tearDown() {
		client.close();
		server.close();
	}

	private RequestExecuter executer() throws Exception {
		client.setNodes(server.getNode(), false);
		client.setupClient();
		return new RequestExecuter(client);
	}

	@Test
	public void testQueryParametersAreSent() throws Exception {
		RequestExecuter ex = executer();
		ex.setMethod("GET");
		ex.setPath("/test/_search");
		ex.setQueryParameter("q", "name:Jan");
		ex.setQueryParameter("size", "5");
		ex.setQueryParameter("empty", "");
		server.setNextResponse(200, "{\"hits\":{}}");
		assertEquals("{\"hits\":{}}", ex.performRequest());
		assertEquals(200, ex.getHttpStatusCode());
		FakeElasticServer.RecordedRequest r = server.getRequests().get(0);
		assertEquals("GET", r.method);
		assertEquals("/test/_search", r.path);
		assertTrue(r.query, r.query.contains("q=name%3AJan") || r.query.contains("q=name:Jan"));
		assertTrue(r.query, r.query.contains("size=5"));
		assertTrue(r.query, r.query.contains("empty") == false);
		// parameters are set again for every request
		ex.performRequest();
		assertNull(server.getRequests().get(1).query);
	}

	/**
	 * 201 Created returned "Created: " in front of the body.
	 */
	@Test
	public void testCreatedReturnsBody() throws Exception {
		RequestExecuter ex = executer();
		ex.setMethod("PUT");
		ex.setPath("test/_doc/1");
		ex.setPayload("{\"a\":1}");
		server.setNextResponse(201, "{\"result\":\"created\"}");
		assertEquals("{\"result\":\"created\"}", ex.performRequest());
		assertEquals(201, ex.getHttpStatusCode());
		FakeElasticServer.RecordedRequest r = server.getRequests().get(0);
		// path without leading slash
		assertEquals("/test/_doc/1", r.path);
		assertEquals("{\"a\":1}", r.body);
	}

	@Test
	public void testErrorStatusReturnsBody() throws Exception {
		RequestExecuter ex = executer();
		ex.setMethod("GET");
		ex.setPath("/missing/_doc/1");
		server.setNextResponse(404, "{\"found\":false}");
		assertEquals("{\"found\":false}", ex.performRequest());
		assertEquals(404, ex.getHttpStatusCode());
		assertEquals("{\"found\":false}", ex.getErrorMessage());
		server.setNextResponse(500, "{\"error\":\"boom\"}");
		assertEquals("{\"error\":\"boom\"}", ex.performRequest());
		assertEquals(500, ex.getHttpStatusCode());
	}

	@Test
	public void testAuthentication() throws Exception {
		client.setUser("elastic");
		client.setPassword("secret");
		RequestExecuter ex = executer();
		ex.setMethod("GET");
		ex.setPath("/_cluster/health");
		ex.performRequest();
		assertEquals("Basic ZWxhc3RpYzpzZWNyZXQ=", server.getRequests().get(0).authorization);
	}

	@Test
	public void testApiKeyReplacesUser() throws Exception {
		client.setUser("elastic");
		client.setPassword("secret");
		client.setApiKey(" VnVhQ2ZHY0JDZGJrUW0tZTVhT3g6dWkybHAyYXhUTm1zeWFrdzl0dk5udw== ");
		RequestExecuter ex = executer();
		ex.setMethod("GET");
		ex.setPath("/_cluster/health");
		ex.performRequest();
		assertEquals("ApiKey VnVhQ2ZHY0JDZGJrUW0tZTVhT3g6dWkybHAyYXhUTm1zeWFrdzl0dk5udw==", server.getRequests().get(0).authorization);
	}

	@Test
	public void testTimeout() throws Exception {
		assertEquals(10000, client.getTimeout());
		client.setTimeoutSeconds(null);
		client.setTimeoutSeconds(0);
		assertEquals(10000, client.getTimeout());
		client.setTimeoutSeconds(0.5);
		assertEquals(500, client.getTimeout());
		server.setDelay(2000);
		RequestExecuter ex = executer();
		ex.setMethod("GET");
		ex.setPath("/slow");
		long start = System.currentTimeMillis();
		try {
			ex.performRequest();
			org.junit.Assert.fail("timeout expected");
		} catch (Exception e) {
			assertTrue(e.getMessage(), e.getMessage().startsWith("Request io-error"));
		}
		assertTrue(System.currentTimeMillis() - start < 1900);
	}

	@Test
	public void testNodes() throws Exception {
		client.setNodes("host1;host2:9300, host3:9201", true);
		client.setupClient();
		StringBuilder sb = new StringBuilder();
		for (org.elasticsearch.client.Node n : client.getLowLevelClient().getNodes()) {
			sb.append(n.getHost().toURI()).append(' ');
		}
		assertEquals("https://host1:9200 https://host2:9300 https://host3:9201 ", sb.toString());
	}

	@Test(expected = IllegalStateException.class)
	public void testNoNodes() throws Exception {
		client.setNodes(" ", false);
		client.setupClient();
	}

}
