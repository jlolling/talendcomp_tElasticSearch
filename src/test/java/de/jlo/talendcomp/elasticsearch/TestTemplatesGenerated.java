package de.jlo.talendcomp.elasticsearch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.talend.core.model.metadata.IMetadataColumn;
import org.talend.core.model.metadata.types.JavaTypesManager;

import de.jlo.talendcomp.javajet.JavaSourceCompiler;
import de.jlo.talendcomp.javajet.JetComponent;
import de.jlo.talendcomp.javajet.mock.FakeConnection;
import de.jlo.talendcomp.javajet.mock.FakeMetadataTable;
import de.jlo.talendcomp.javajet.mock.FakeNode;
import de.jlo.talendcomp.javajet.mock.FakeProcess;

/**
 * Generates the job code from the real templates (mock-talend-javajet), compiles it and runs it
 * against the {@link FakeElasticServer}.
 *
 * <pre>
 * [tFixedFlowInput_1 --row1--&gt;] tElasticSearchRequest_1 [--row2--&gt; tLogRow_1]
 * tFixedFlowInput_1 --row1--&gt; tElasticSearchIndexOutput_1
 *    OnSubjobError: tElasticSearchIndexErrors_1 [--row3--&gt; tLogRow_2]
 * </pre>
 */
public class TestTemplatesGenerated {

	/**
	 * Implemented by the compiled job class. A row is an Object[] with the values in schema order.
	 */
	public interface Job {

		Map<String, Object> getGlobalMap();

		/**
		 * @return the rows of the output flow (empty without output flow)
		 */
		List<Object[]> run(List<Object[]> rows) throws Exception;

	}

	private static JetComponent request;
	private static JetComponent indexOutput;
	private static JetComponent indexErrors;
	private FakeElasticServer server;

	@BeforeClass
	public static void loadComponents() {
		request = JetComponent.load(Paths.get("src/main/components/tElasticSearchRequest"));
		indexOutput = JetComponent.load(Paths.get("src/main/components/tElasticSearchIndexOutput"));
		indexErrors = JetComponent.load(Paths.get("src/main/components/tElasticSearchIndexErrors"));
	}

	@Before
	public void startServer() throws Exception {
		server = new FakeElasticServer();
	}

	@After
	public void stopServer() {
		server.close();
	}

	private String nodes() {
		return "\"" + server.getNode() + "\"";
	}

	private static void setParams(FakeNode node, Object... params) {
		for (int i = 0; i < params.length; i += 2) {
			node.setParam((String) params[i], params[i + 1]);
		}
	}

	/**
	 * The row class as Studio generates it (rowXStruct).
	 */
	private static String rowStruct(String connName, FakeMetadataTable table) {
		StringBuilder sb = new StringBuilder("public static class " + connName + "Struct {\n");
		for (IMetadataColumn col : table.getListColumns()) {
			sb.append("  public ").append(JavaTypesManager.getTypeToGenerate(col.getTalendType(), col.isNullable()))
					.append(' ').append(col.getLabel()).append(";\n");
		}
		return sb.append("}\n").toString();
	}

	private static String fillRow(String connName, FakeMetadataTable table) {
		StringBuilder sb = new StringBuilder(connName + "Struct " + connName + " = new " + connName + "Struct();\n");
		int i = 0;
		for (IMetadataColumn col : table.getListColumns()) {
			sb.append(connName).append('.').append(col.getLabel()).append(" = (")
					.append(JavaTypesManager.getTypeToGenerate(col.getTalendType(), true)).append(") values[").append(i++).append("];\n");
		}
		return sb.toString();
	}

	private static String collectRow(String connName, FakeMetadataTable table) {
		StringBuilder sb = new StringBuilder("result.add(new Object[] {");
		for (IMetadataColumn col : table.getListColumns()) {
			sb.append(connName).append('.').append(col.getLabel()).append(", ");
		}
		return sb.append("});\n").toString();
	}

	private static Job compile(String className, String src) throws Exception {
		try {
			Class<?> jobClass = new JavaSourceCompiler().compile("jobgen." + className, src);
			return (Job) jobClass.getDeclaredConstructor().newInstance();
		} catch (RuntimeException e) {
			StringBuilder sb = new StringBuilder();
			String[] lines = src.split("\n");
			for (int i = 0; i < lines.length; i++) {
				sb.append(String.format("%4d ", i + 1)).append(lines[i]).append('\n');
			}
			throw new IllegalStateException(e.getMessage() + "\n----- generated job:\n" + sb, e);
		}
	}

	private static StringBuilder jobHeader(String className) {
		StringBuilder src = new StringBuilder();
		src.append("package jobgen;\n");
		src.append("public class ").append(className).append(" implements ").append(Job.class.getCanonicalName()).append(" {\n");
		src.append("public final java.util.Map<String, Object> globalMap = new java.util.HashMap<>();\n");
		src.append("public java.util.Map<String, Object> getGlobalMap() { return globalMap; }\n");
		return src;
	}

	// ---------------------------------------------------------------- tElasticSearchRequest

	private static FakeMetadataTable requestOutputSchema() {
		return new FakeMetadataTable("out")
				.addColumn("statusCode", "id_Integer", false)
				.addColumn("body", "id_String", true);
	}

	/**
	 * @param input schema of an input flow row1 or null for a start component
	 * @param withOutput connects row2 with statusCode, body and the input columns
	 */
	private Job createRequestJob(FakeMetadataTable input, boolean withOutput, Object... params) throws Exception {
		FakeProcess process = new FakeProcess("request_job");
		FakeNode node = process.addNode(request.createNode("tElasticSearchRequest_1"));
		FakeMetadataTable output = requestOutputSchema();
		if (input != null) {
			for (IMetadataColumn col : input.getListColumns()) {
				output.addColumn(col.getLabel(), col.getTalendType(), col.isNullable());
			}
		}
		node.setSchema(output.copy("tElasticSearchRequest_1"));
		node.setParam("NODES", nodes());
		setParams(node, params);
		if (input != null) {
			FakeNode source = process.addNode(new FakeNode("tFixedFlowInput_1", "tFixedFlowInput")).setSchema(input.copy("tFixedFlowInput_1"));
			FakeConnection.connect(source, node, "row1");
		}
		if (withOutput) {
			FakeNode target = process.addNode(new FakeNode("tLogRow_1", "tLogRow")).setSchema(output.copy("tLogRow_1"));
			FakeConnection.connect(node, target, "row2");
		}
		String className = "RequestJob" + System.nanoTime();
		StringBuilder src = jobHeader(className);
		if (input != null) {
			src.append(rowStruct("row1", input));
		}
		if (withOutput) {
			src.append(rowStruct("row2", output));
		}
		src.append("public java.util.List<Object[]> run(java.util.List<Object[]> rows) throws Exception {\n");
		src.append("java.util.List<Object[]> result = new java.util.ArrayList<>();\n");
		if (withOutput) {
			src.append("row2Struct row2 = new row2Struct();\n");
		}
		src.append(request.generate(JetComponent.BEGIN, node));
		if (input != null) {
			src.append("for (Object[] values : rows) {\n");
			src.append(fillRow("row1", input));
		}
		src.append(request.generate(JetComponent.MAIN, node));
		if (withOutput) {
			src.append(collectRow("row2", output));
		}
		if (input != null) {
			src.append("}\n");
		}
		src.append(request.generate(JetComponent.END, node));
		src.append("return result;\n}\n}\n");
		return compile(className, src.toString());
	}

	@Test
	public void testRequestStartComponentWithPayloadField() throws Exception {
		server.setNextResponse(200, "{\"hits\":{\"total\":{\"value\":1}}}");
		Job job = createRequestJob(null, true,
				"METHOD", "POST",
				"PATH", "\"/products/_search\"",
				"SETUP", "READ_FROM_INPUT",
				"REQUEST_PAYLOAD_CONTENT", "\"{\\\"query\\\":{\\\"match_all\\\":{}}}\"");
		List<Object[]> out = job.run(null);
		assertEquals(1, out.size());
		assertEquals(200, out.get(0)[0]);
		assertEquals("{\"hits\":{\"total\":{\"value\":1}}}", out.get(0)[1]);
		FakeElasticServer.RecordedRequest r = server.getRequests().get(0);
		assertEquals("POST", r.method);
		assertEquals("/products/_search", r.path);
		assertEquals("{\"query\":{\"match_all\":{}}}", r.body);
		assertEquals(1, job.getGlobalMap().get("tElasticSearchRequest_1_NB_LINE"));
		assertEquals(200, job.getGlobalMap().get("tElasticSearchRequest_1_STATUS_CODE"));
		assertEquals("{\"hits\":{\"total\":{\"value\":1}}}", job.getGlobalMap().get("tElasticSearchRequest_1_RESPONSE"));
	}

	/**
	 * Query parameters were never sent before 4.1.
	 */
	@Test
	public void testRequestQueryParameters() throws Exception {
		Map<String, String> row = new HashMap<>();
		row.put("NAME", "\"_source_includes\"");
		row.put("VALUE", "\"name,price\"");
		Map<String, String> emptyRow = new HashMap<>();
		emptyRow.put("NAME", "\"\"");
		emptyRow.put("VALUE", "\"\"");
		Job job = createRequestJobWithQuery(Arrays.asList(row, emptyRow));
		job.run(null);
		FakeElasticServer.RecordedRequest r = server.getRequests().get(0);
		assertEquals("GET", r.method);
		assertEquals("/products/_doc/4711", r.path);
		assertEquals("_source_includes=name%2Cprice", r.query);
	}

	private Job createRequestJobWithQuery(List<Map<String, String>> queryRows) throws Exception {
		FakeProcess process = new FakeProcess("request_job");
		FakeNode node = process.addNode(request.createNode("tElasticSearchRequest_1"));
		node.setSchema(requestOutputSchema().copy("tElasticSearchRequest_1"));
		node.setParam("NODES", nodes());
		node.setParam("METHOD", "GET");
		node.setParam("PATH", "\"/products/_doc/4711\"");
		for (Map<String, String> row : queryRows) {
			node.addTableRow("QUERY", row);
		}
		String className = "RequestJob" + System.nanoTime();
		StringBuilder src = jobHeader(className);
		src.append("public java.util.List<Object[]> run(java.util.List<Object[]> rows) throws Exception {\n");
		src.append(request.generate(JetComponent.BEGIN, node));
		src.append(request.generate(JetComponent.MAIN, node));
		src.append(request.generate(JetComponent.END, node));
		src.append("return null;\n}\n}\n");
		return compile(className, src.toString());
	}

	/**
	 * Payload from an input column; the other input columns are passed through.
	 */
	@Test
	public void testRequestPayloadFromFlow() throws Exception {
		FakeMetadataTable input = new FakeMetadataTable("in")
				.addColumn("id", "id_String", true)
				.addColumn("payload", "id_Object", true);
		server.setNextResponse(201, "{\"result\":\"created\"}");
		Job job = createRequestJob(input, true,
				"METHOD", "PUT",
				"PATH", "\"/products/_doc/\" + row1.id",
				"SETUP", "READ_FROM_FLOW",
				"REQUEST_PAYLOAD_INPUT_COLUMN", "payload");
		List<Object[]> out = job.run(Arrays.asList(
				new Object[] { "a1", "{\"name\":\"Jan\"}" },
				new Object[] { "a2", new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"name\":\"Lolling\"}") }));
		assertEquals(2, out.size());
		assertEquals(201, out.get(0)[0]);
		assertEquals("{\"result\":\"created\"}", out.get(0)[1]);
		assertEquals("a1", out.get(0)[2]);
		assertEquals("{\"name\":\"Jan\"}", out.get(0)[3]);
		assertEquals("a2", out.get(1)[2]);
		List<FakeElasticServer.RecordedRequest> requests = server.getRequests();
		assertEquals("/products/_doc/a1", requests.get(0).path);
		assertEquals("{\"name\":\"Jan\"}", requests.get(0).body);
		assertEquals("/products/_doc/a2", requests.get(1).path);
		assertEquals("{\"name\":\"Lolling\"}", requests.get(1).body);
		assertEquals(2, job.getGlobalMap().get("tElasticSearchRequest_1_NB_LINE"));
	}

	/**
	 * The payload settings are hidden for GET and DELETE and must have no effect.
	 */
	@Test
	public void testRequestGetIgnoresHiddenPayload() throws Exception {
		FakeMetadataTable input = new FakeMetadataTable("in")
				.addColumn("payload", "id_String", true);
		Job job = createRequestJob(input, false,
				"METHOD", "DELETE",
				"PATH", "\"/products\"",
				"SETUP", "READ_FROM_FLOW",
				"REQUEST_PAYLOAD_INPUT_COLUMN", "payload");
		job.run(Arrays.<Object[]>asList(new Object[] { "{\"x\":1}" }));
		FakeElasticServer.RecordedRequest r = server.getRequests().get(0);
		assertEquals("DELETE", r.method);
		assertEquals("", r.body);
	}

	@Test
	public void testRequestErrorStatusDoesNotFail() throws Exception {
		server.setNextResponse(404, "{\"error\":\"index_not_found_exception\"}");
		Job job = createRequestJob(null, true,
				"METHOD", "GET",
				"PATH", "\"/missing/_search\"");
		List<Object[]> out = job.run(null);
		assertEquals(404, out.get(0)[0]);
		assertEquals("{\"error\":\"index_not_found_exception\"}", out.get(0)[1]);
	}

	@Test
	public void testRequestAuthentication() throws Exception {
		Job job = createRequestJob(null, false,
				"PATH", "\"/_cluster/health\"",
				"USE_AUTHENTICATION", true,
				"USER", "\"elastic\"",
				"PASSWORD", "\"secret\"");
		job.run(null);
		assertEquals("Basic ZWxhc3RpYzpzZWNyZXQ=", server.getRequests().get(0).authorization);
	}

	/**
	 * A hidden API key (method user and password) has no effect.
	 */
	@Test
	public void testRequestAuthenticationMethods() throws Exception {
		createRequestJob(null, false,
				"PATH", "\"/_cluster/health\"",
				"USE_AUTHENTICATION", true,
				"AUTHENTICATION_METHOD", "API_KEY",
				"API_KEY", "\"a2V5aWQ6c2VjcmV0\"",
				"USER", "\"elastic\"",
				"PASSWORD", "\"secret\"").run(null);
		assertEquals("ApiKey a2V5aWQ6c2VjcmV0", server.getRequests().get(0).authorization);
		createRequestJob(null, false,
				"PATH", "\"/_cluster/health\"",
				"USE_AUTHENTICATION", true,
				"AUTHENTICATION_METHOD", "BASIC",
				"API_KEY", "\"a2V5aWQ6c2VjcmV0\"",
				"USER", "\"elastic\"",
				"PASSWORD", "\"secret\"").run(null);
		assertEquals("Basic ZWxhc3RpYzpzZWNyZXQ=", server.getRequests().get(1).authorization);
		// authentication off: no header, although the hidden fields are filled
		createRequestJob(null, false,
				"PATH", "\"/_cluster/health\"",
				"AUTHENTICATION_METHOD", "API_KEY",
				"API_KEY", "\"a2V5aWQ6c2VjcmV0\"").run(null);
		assertNull(server.getRequests().get(2).authorization);
	}

	@Test
	public void testRequestDieOnErrorStatus() throws Exception {
		server.setNextResponse(404, "{\"found\":false}");
		Job job = createRequestJob(null, true,
				"PATH", "\"/products/_doc/1\"",
				"DIE_ON_ERROR_STATUS", true);
		try {
			job.run(null);
			org.junit.Assert.fail("status 404 must fail");
		} catch (Exception e) {
			assertEquals("Status 404: {\"found\":false}", e.getMessage());
		}
		assertEquals("Request failed: Status 404: {\"found\":false}", job.getGlobalMap().get("tElasticSearchRequest_1_ERROR_MESSAGE"));
		assertEquals(404, job.getGlobalMap().get("tElasticSearchRequest_1_STATUS_CODE"));
		server.setNextResponse(201, "{}");
		assertEquals(201, job.run(null).get(0)[0]);
	}

	@Test
	public void testRequestTimeout() throws Exception {
		server.setDelay(3000);
		Job job = createRequestJob(null, false,
				"PATH", "\"/slow\"",
				"TIMEOUT_IN_SEC", "1");
		long start = System.currentTimeMillis();
		try {
			job.run(null);
			org.junit.Assert.fail("timeout expected");
		} catch (Exception e) {
			assertTrue(e.getMessage(), e.getMessage().startsWith("Request io-error"));
		}
		assertTrue(System.currentTimeMillis() - start < 2900);
	}

	@Test
	public void testRequestNoServer() throws Exception {
		Job job = createRequestJob(null, false,
				"PATH", "\"/\"",
				"NODES", "\"\"");
		try {
			job.run(null);
		} catch (IllegalStateException e) {
			assertTrue(e.getMessage(), e.getMessage().contains("No hosts defined"));
		}
		assertTrue(String.valueOf(job.getGlobalMap().get("tElasticSearchRequest_1_ERROR_MESSAGE")).startsWith("Setup ElasticSearch client failed"));
	}

	// ---------------------------------------------------------------- tElasticSearchIndexOutput and tElasticSearchIndexErrors

	private static FakeMetadataTable indexSchema() {
		return new FakeMetadataTable("in")
				.addColumn("key", "id_Object", false)
				.addColumn("json", "id_Object", true)
				.addColumn("delete", "id_Boolean", false);
	}

	private static FakeMetadataTable errorSchema() {
		return new FakeMetadataTable("err")
				.addColumn("key", "id_Object", false)
				.addColumn("operation", "id_String", true)
				.addColumn("failure_message", "id_String", true);
	}

	/**
	 * The index subjob; when it fails, tElasticSearchIndexErrors runs like with OnSubjobError.
	 * @param errorsComponent 0: no tElasticSearchIndexErrors, 1: without output flow, 2: with output flow row3
	 * @return the rows of row3; the exception of the index subjob is in globalMap "subjob_error"
	 */
	private Job createIndexJob(int errorsComponent, Object... params) throws Exception {
		FakeProcess process = new FakeProcess("index_job");
		FakeMetadataTable input = indexSchema();
		FakeNode source = process.addNode(new FakeNode("tFixedFlowInput_1", "tFixedFlowInput")).setSchema(input.copy("tFixedFlowInput_1"));
		FakeNode node = process.addNode(indexOutput.createNode("tElasticSearchIndexOutput_1")).setSchema(input.copy("tElasticSearchIndexOutput_1"));
		node.setParam("NODES", nodes());
		node.setParam("INDEX", "\"products\"");
		setParams(node, params);
		FakeConnection.connect(source, node, "row1");
		FakeNode errors = null;
		if (errorsComponent > 0) {
			errors = process.addNode(indexErrors.createNode("tElasticSearchIndexErrors_1")).setSchema(errorSchema().copy("tElasticSearchIndexErrors_1"));
			errors.setParam("ELASTIC_COMPONENT", "tElasticSearchIndexOutput_1");
			errors.setParam("CLEAR_ERRORS", true);
			if (errorsComponent == 2) {
				FakeNode target = process.addNode(new FakeNode("tLogRow_2", "tLogRow")).setSchema(errorSchema().copy("tLogRow_2"));
				FakeConnection.connect(errors, target, "row3");
			}
		}
		String className = "IndexJob" + System.nanoTime();
		StringBuilder src = jobHeader(className);
		src.append(rowStruct("row1", input));
		if (errorsComponent == 2) {
			src.append(rowStruct("row3", errorSchema()));
		}
		src.append("public java.util.List<Object[]> run(java.util.List<Object[]> rows) throws Exception {\n");
		src.append("java.util.List<Object[]> result = new java.util.ArrayList<>();\n");
		src.append("try {\n");
		src.append(indexOutput.generate(JetComponent.BEGIN, node));
		src.append("for (Object[] values : rows) {\n");
		src.append(fillRow("row1", input));
		src.append(indexOutput.generate(JetComponent.MAIN, node));
		src.append("}\n");
		src.append(indexOutput.generate(JetComponent.END, node));
		src.append("} catch (Exception subjobError) {\n");
		src.append("globalMap.put(\"subjob_error\", subjobError);\n");
		if (errors != null) {
			if (errorsComponent == 2) {
				src.append("row3Struct row3 = new row3Struct();\n");
			}
			src.append(indexErrors.generate(JetComponent.BEGIN, errors));
			if (errorsComponent == 2) {
				src.append(collectRow("row3", errorSchema()));
			}
			src.append(indexErrors.generate(JetComponent.END, errors));
		}
		src.append("}\n");
		src.append("return result;\n}\n}\n");
		return compile(className, src.toString());
	}

	private static List<Object[]> documents(String... keys) {
		List<Object[]> rows = new ArrayList<>();
		for (String key : keys) {
			if (key.startsWith("-")) {
				rows.add(new Object[] { key.substring(1), null, true });
			} else {
				rows.add(new Object[] { key, "{\"name\":\"" + key + "\"}", false });
			}
		}
		return rows;
	}

	@Test
	public void testIndexOutputBatches() throws Exception {
		Job job = createIndexJob(0, "BATCH_SIZE", "2");
		job.run(documents("a", "b", "c", "-d", "e"));
		assertNull(job.getGlobalMap().get("subjob_error"));
		List<FakeElasticServer.RecordedRequest> bulks = server.getBulkRequests();
		assertEquals(3, bulks.size());
		assertEquals("/_bulk", bulks.get(0).path);
		assertTrue(bulks.get(1).body, bulks.get(1).body.contains("{\"delete\":{\"_index\":\"products\",\"_id\":\"d\""));
		assertEquals(5, job.getGlobalMap().get("tElasticSearchIndexOutput_1_NB_LINE"));
		assertEquals(4, job.getGlobalMap().get("tElasticSearchIndexOutput_1_NB_LINE_INDEXED"));
		assertEquals(1, job.getGlobalMap().get("tElasticSearchIndexOutput_1_NB_LINE_DELETED"));
	}

	/**
	 * The default batch size and an empty Object Type (not used since Elasticsearch 7).
	 */
	@Test
	public void testIndexOutputDefaults() throws Exception {
		Job job = createIndexJob(0, "OBJECT_TYPE", "");
		job.run(documents("a", "b"));
		assertNull(job.getGlobalMap().get("subjob_error"));
		assertEquals(1, server.getBulkRequests().size());
		assertEquals(2, job.getGlobalMap().get("tElasticSearchIndexOutput_1_NB_LINE"));
	}

	@Test
	public void testIndexOutputReplaceDocuments() throws Exception {
		Job job = createIndexJob(0, "REPLACE_DOCUMENTS", true, "TIMEOUT_IN_SEC", "30", "USE_AUTHENTICATION", true,
				"AUTHENTICATION_METHOD", "API_KEY", "API_KEY", "\"a2V5aWQ6c2VjcmV0\"");
		job.run(documents("a", "-b"));
		assertNull(job.getGlobalMap().get("subjob_error"));
		FakeElasticServer.RecordedRequest bulk = server.getBulkRequests().get(0);
		String[] lines = bulk.body.split("\n");
		assertTrue(lines[0], lines[0].startsWith("{\"index\":{\"_index\":\"products\",\"_id\":\"a\""));
		assertEquals("{\"name\":\"a\"}", lines[1]);
		assertTrue(lines[2], lines[2].startsWith("{\"delete\":"));
		assertEquals("ApiKey a2V5aWQ6c2VjcmV0", bulk.authorization);
	}

	@Test
	public void testIndexOutputMergeIsDefault() throws Exception {
		Job job = createIndexJob(0);
		job.run(documents("a"));
		String[] lines = server.getBulkRequests().get(0).body.split("\n");
		assertTrue(lines[0], lines[0].startsWith("{\"update\":"));
		assertTrue(lines[1], lines[1].contains("\"doc\":{\"name\":\"a\"}"));
	}

	@Test
	public void testIndexOutputNullKey() throws Exception {
		Job job = createIndexJob(0);
		List<Object[]> rows = documents("a");
		rows.get(0)[0] = null;
		job.run(rows);
		assertNotNull(job.getGlobalMap().get("subjob_error"));
		assertTrue(String.valueOf(job.getGlobalMap().get("tElasticSearchIndexOutput_1_ERROR_MESSAGE")).contains("Key cannot be null"));
	}

	@Test
	public void testIndexErrorsWithOutputFlow() throws Exception {
		Job job = createIndexJob(2, "BATCH_SIZE", "10");
		List<Object[]> errors = job.run(documents("a", "fail1", "b", "-fail2"));
		Exception subjobError = (Exception) job.getGlobalMap().get("subjob_error");
		assertNotNull(subjobError);
		assertTrue(String.valueOf(job.getGlobalMap().get("tElasticSearchIndexOutput_1_ERROR_MESSAGE")).startsWith("Final bulk request failed"));
		// set although the final request failed
		assertEquals(4, job.getGlobalMap().get("tElasticSearchIndexOutput_1_NB_LINE"));
		assertEquals(2, errors.size());
		assertEquals("fail1", errors.get(0)[0]);
		assertEquals("update", errors.get(0)[1]);
		assertTrue(String.valueOf(errors.get(0)[2]), String.valueOf(errors.get(0)[2]).contains("failed to parse document fail1"));
		assertEquals("fail2", errors.get(1)[0]);
		assertEquals("delete", errors.get(1)[1]);
		assertEquals(2, job.getGlobalMap().get("tElasticSearchIndexErrors_1_NB_LINE"));
		assertEquals(2, job.getGlobalMap().get("tElasticSearchIndexErrors_1_COUNT_ERRORS"));
		// Clear errors after reading
		de.jlo.talendcomp.elasticsearch.IndexOutput out = (de.jlo.talendcomp.elasticsearch.IndexOutput) job.getGlobalMap().get("tElasticSearchIndexOutput_1");
		assertEquals(0, out.getCountErrors());
	}

	/**
	 * Without output flow the generated code did not compile (i_ declared only with the flow).
	 */
	@Test
	public void testIndexErrorsWithoutOutputFlow() throws Exception {
		Job job = createIndexJob(1);
		job.run(documents("fail1"));
		assertEquals(1, job.getGlobalMap().get("tElasticSearchIndexErrors_1_COUNT_ERRORS"));
		assertEquals(0, job.getGlobalMap().get("tElasticSearchIndexErrors_1_NB_LINE"));
	}

}
