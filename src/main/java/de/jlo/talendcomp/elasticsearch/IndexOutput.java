package de.jlo.talendcomp.elasticsearch;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.delete.DeleteRequest;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.action.update.UpdateRequest;
import org.elasticsearch.common.bytes.BytesArray;
import org.elasticsearch.common.bytes.BytesReference;
import org.elasticsearch.xcontent.XContentType;

public class IndexOutput {
	
	private ElasticClient elasticClient = null;
	private BulkRequest bulkRequest = null;
	private int currentRowNum = 0;
	private int countUpserted = 0;
	private int countDeleted = 0;
	private int batchSize = 1000;
	private String index = null;
	private String objectType = null;
	private boolean replaceDocuments = false;
	private List<IndexError> listErrors = new ArrayList<IndexError>();
	
	public IndexOutput(ElasticClient client) {
		if (client == null) {
			throw new IllegalArgumentException("Client cannot be null");
		}
		this.elasticClient = client;
	}
	
	public void initialize() throws Exception {
		bulkRequest = null;
		listErrors = new ArrayList<IndexError>();
	}
	
	public void addDocumentForDelete(Object key) throws Exception {
		if (key == null) {
			throw new Exception("Add document for delete failed: Key cannot be null");
		}
		String id = String.valueOf(key);
		DeleteRequest deleteRequest = new DeleteRequest(index, id);
		if (bulkRequest == null) {
			bulkRequest = new BulkRequest();
		}
		bulkRequest.add(deleteRequest);
		currentRowNum++;
		countDeleted++;
	}
	
	/**
	 * adds a json document
	 * @param json the document to index
	 * @param key the key of the document
	 */
	public void addDocumentForUpsert(Object key, Object json) throws Exception {
		if (key == null) {
			throw new Exception("Add document for upsert failed: Key cannot be null");
		}
		if (json == null) {
			throw new Exception("Add document for upsert failed: Json content cannot be null");
		}
		String id = String.valueOf(key);
		BytesReference br = createBytesReferences(json);
		IndexRequest indexRequest = new IndexRequest(index)
				.source(br, XContentType.JSON).id(id);
		if (bulkRequest == null) {
			bulkRequest = new BulkRequest();
		}
		if (replaceDocuments) {
			// creates the document or replaces an existing one completely
			bulkRequest.add(indexRequest);
		} else {
			// creates the document or merges the fields into an existing one
			UpdateRequest updateRequest = new UpdateRequest(index, id)
					.doc(br, XContentType.JSON)
					.upsert(indexRequest);
			bulkRequest.add(updateRequest);
		}
		currentRowNum++;
		countUpserted++;
	}
	
	private BytesReference createBytesReferences(Object value) {
		if (value instanceof String) {
			byte[] array = ((String) value).getBytes(Charset.forName("UTF-8"));
			return new BytesArray(array);
		} else if (value != null) {
			byte[] array = value.toString().getBytes(Charset.forName("UTF-8"));
			return new BytesArray(array);
		} else {
			return null;
		}
	}

	public void executeBulk() throws Exception {
		executeBulk(false);
	}
	
	public void executeBulkFinal() throws Exception {
		executeBulk(true);
	}
	
	public int getCountErrors() {
		return listErrors.size();
	}
	
	public IndexError getIndexError(int i) {
		return listErrors.get(i);
	}
	
	public void clearIndexErrors() {
		listErrors.clear();
	}
	
	/**
	 * Adds the content and key (given by the setValue method) to the bulk request and if the 
	 * number of batches is reached, the bulk request will be executed
	 * @param finalRequest true = run the request with the last values at the end of the flow
	 * @throws Exception
	 */
	public void executeBulk(boolean finalRequest) throws Exception {
		if (bulkRequest != null && (finalRequest || (currentRowNum % batchSize == 0))) {
			BulkResponse bulkResponse = elasticClient.executeBulk(bulkRequest);
			if (bulkResponse.hasFailures()) {
				StringBuilder sb = new StringBuilder();
				sb.append("Bulk request failed:\n");
				BulkItemResponse[] birs = bulkResponse.getItems();
				for (BulkItemResponse br : birs) {
					if (br.isFailed()) {
						IndexError ie = new IndexError();
						ie.setOperation(br.getOpType().getLowercase());
						ie.setId(br.getId());
						ie.setMessage(br.getFailureMessage());
						sb.append(ie.getOperation());
						sb.append("> Id: ");
						sb.append(ie.getId());
						sb.append(" failed: ");
						sb.append(ie.getMessage());
						sb.append("\n");
						listErrors.add(ie);
					}
				}
				String message = "Bulk request for index: " + index + (objectType != null ? " type: " + objectType : "") + " failed: " + sb.toString();
				throw new Exception(message);
			}
			bulkRequest.requests().clear();
			bulkRequest = null;
		}
	}

	public String getIndex() {
		return index;
	}

	public void setIndex(String index) {
		if (index == null || index.trim().isEmpty()) {
			throw new IllegalArgumentException("index cannot be null or empty");
		}
		this.index = index.trim();
	}

	public String getObjectType() {
		return objectType;
	}

	/**
	 * Mapping types do not exist any more since Elasticsearch 7, the value is only part of error messages.
	 * @param objectType can be null or empty
	 */
	public void setObjectType(String objectType) {
		if (objectType == null || objectType.trim().isEmpty()) {
			this.objectType = null;
		} else {
			this.objectType = objectType.trim();
		}
	}

	public boolean isReplaceDocuments() {
		return replaceDocuments;
	}

	/**
	 * @param replaceDocuments true: index operation (replace an existing document), false: update with upsert (merge)
	 */
	public void setReplaceDocuments(Boolean replaceDocuments) {
		this.replaceDocuments = replaceDocuments != null && replaceDocuments.booleanValue();
	}

	public int getBatchSize() {
		return batchSize;
	}

	public void setBatchSize(Integer batchSize) {
		if (batchSize != null) {
			if (batchSize <= 0) {
				throw new IllegalArgumentException("batchSize must be greater than 0");
			}
			this.batchSize = batchSize;
		}
	}
	
	public int getCountProcessed() {
		return currentRowNum;
	}

	public int getCountIndexed() {
		return countUpserted;
	}

	public int getCountDeleted() {
		return countDeleted;
	}
	
}
