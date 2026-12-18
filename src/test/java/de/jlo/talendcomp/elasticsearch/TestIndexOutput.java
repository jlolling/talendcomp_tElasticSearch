package de.jlo.talendcomp.elasticsearch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * IndexOutput against the {@link FakeElasticServer}.
 */
public class TestIndexOutput {

	private FakeElasticServer server;
	private ElasticClient client;

	@Before
	public void setup() throws Exception {
		server = new FakeElasticServer();
		client = new ElasticClient();
		client.setNodes(server.getNode(), false);
		client.setupClient();
	}

	@After
	public void tearDown() {
		client.close();
		server.close();
	}

	private IndexOutput createOutput(Integer batchSize) throws Exception {
		IndexOutput out = new IndexOutput(client);
		out.setIndex("test");
		out.setObjectType(null);
		out.setBatchSize(batchSize);
		out.initialize();
		return out;
	}

	@Test
	public void testUpsertInBatches() throws Exception {
		IndexOutput out = createOutput(10);
		for (int i = 0; i < 25; i++) {
			out.addDocumentForUpsert(i, "{\"number\":" + i + ",\"name\":\"Jan" + i + "\"}");
			out.executeBulk();
		}
		assertEquals(2, server.getBulkRequests().size());
		out.executeBulkFinal();
		List<FakeElasticServer.RecordedRequest> bulks = server.getBulkRequests();
		assertEquals(3, bulks.size());
		// 10 documents: action line and document line each
		assertEquals(20, bulks.get(0).body.split("\n").length);
		assertEquals(10, bulks.get(2).body.split("\n").length);
		String[] lines = bulks.get(0).body.split("\n");
		assertEquals("test", new ObjectMapper().readTree(lines[0]).get("update").get("_index").asText());
		assertEquals("0", new ObjectMapper().readTree(lines[0]).get("update").get("_id").asText());
		assertTrue(lines[1], lines[1].contains("\"doc\":{\"number\":0,\"name\":\"Jan0\"}"));
		assertTrue(lines[1], lines[1].contains("\"upsert\":{\"number\":0"));
		assertEquals(25, out.getCountProcessed());
		assertEquals(25, out.getCountIndexed());
		assertEquals(0, out.getCountErrors());
	}

	/**
	 * Replace documents: index operation, the document line is the document itself.
	 */
	@Test
	public void testReplaceDocuments() throws Exception {
		IndexOutput out = createOutput(10);
		out.setReplaceDocuments(true);
		out.addDocumentForUpsert("a", "{\"x\":1}");
		out.addDocumentForUpsert("fail1", "{\"x\":2}");
		try {
			out.executeBulkFinal();
			fail("failed document must throw");
		} catch (Exception e) {
			// expected
		}
		String[] lines = server.getBulkRequests().get(0).body.split("\n");
		assertEquals(4, lines.length);
		assertTrue(lines[0], lines[0].startsWith("{\"index\":{\"_index\":\"test\",\"_id\":\"a\""));
		assertEquals("{\"x\":1}", lines[1]);
		assertEquals("index", out.getIndexError(0).getOperation());
		assertEquals(2, out.getCountIndexed());
	}

	@Test
	public void testJsonNodeAndDelete() throws Exception {
		IndexOutput out = createOutput(null);
		out.addDocumentForUpsert("a", new ObjectMapper().readTree("{\"x\":\"ä\"}"));
		out.addDocumentForDelete("b");
		out.executeBulk();
		assertEquals(0, server.getBulkRequests().size());
		out.executeBulkFinal();
		String[] lines = server.getBulkRequests().get(0).body.split("\n");
		assertEquals(3, lines.length);
		assertTrue(lines[1], lines[1].contains("{\"x\":\"ä\"}"));
		assertTrue(lines[2], lines[2].startsWith("{\"delete\":{\"_index\":\"test\",\"_id\":\"b\""));
		assertEquals(2, out.getCountProcessed());
		assertEquals(1, out.getCountIndexed());
		assertEquals(1, out.getCountDeleted());
	}

	@Test
	public void testFinalWithoutDocuments() throws Exception {
		IndexOutput out = createOutput(10);
		out.executeBulkFinal();
		assertEquals(0, server.getBulkRequests().size());
	}

	@Test
	public void testFailedDocumentsAreCollected() throws Exception {
		IndexOutput out = createOutput(10);
		out.addDocumentForUpsert("ok1", "{}");
		out.addDocumentForUpsert("fail1", "{}");
		out.addDocumentForDelete("fail2");
		try {
			out.executeBulkFinal();
			fail("bulk with failed documents must throw");
		} catch (Exception e) {
			assertTrue(e.getMessage(), e.getMessage().contains("Bulk request for index: test failed"));
			assertTrue(e.getMessage(), e.getMessage().contains("Id: fail1 failed"));
		}
		assertEquals(2, out.getCountErrors());
		assertEquals("fail1", out.getIndexError(0).getId());
		assertEquals("update", out.getIndexError(0).getOperation());
		assertTrue(out.getIndexError(0).getMessage().contains("failed to parse document fail1"));
		assertEquals("delete", out.getIndexError(1).getOperation());
		out.clearIndexErrors();
		assertEquals(0, out.getCountErrors());
	}

	@Test
	public void testObjectTypeIsOptional() throws Exception {
		IndexOutput out = new IndexOutput(client);
		out.setObjectType("");
		assertNull(out.getObjectType());
		out.setObjectType(" doc ");
		assertEquals("doc", out.getObjectType());
	}

	@Test(expected = IllegalArgumentException.class)
	public void testNegativeBatchSize() throws Exception {
		new IndexOutput(client).setBatchSize(-1);
	}

	@Test(expected = Exception.class)
	public void testKeyRequired() throws Exception {
		createOutput(10).addDocumentForUpsert(null, "{}");
	}

}
