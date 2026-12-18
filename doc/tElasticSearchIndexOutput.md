# tElasticSearchIndexOutput

Talend component that writes JSON documents into an Elasticsearch index with bulk requests, and deletes documents.

> **Applies to:** component version 5.0 (`pom.xml`), code state December 2026.
> **Related components:** [tElasticSearchIndexErrors](tElasticSearchIndexErrors.md) returns the documents that failed, [tElasticSearchRequest](tElasticSearchRequest.md) sends any other request.

## Contents

1. [How it works](#how-it-works)
2. [Installation](#installation)
3. [Basic settings](#basic-settings)
4. [Advanced settings](#advanced-settings)
5. [Schema](#schema)
6. [Index, update and delete](#index-update-and-delete)
7. [Batches and error handling](#batches-and-error-handling)
8. [Return values](#return-values)
9. [Scenario](#scenario)
10. [Known limitations](#known-limitations)
11. [Troubleshooting](#troubleshooting)

## How it works

Every input row is one document operation: write the document `json` with the id `key`, or delete the document with the id `key`. The operations are collected and sent as one bulk request (`POST /_bulk`) when *Batch Size* rows have been added; the rest is sent at the end of the flow. This is the way Elasticsearch recommends to load many documents.

The component uses the Elasticsearch High Level REST Client 7.17 in API compatibility mode (header `compatible-with=7`), so it works with Elasticsearch 7 and 8. Before the first bulk request the client reads the cluster information (`GET /`) to check that the server is Elasticsearch. The client distributes the requests over all configured nodes (round robin) and tries the next node if one cannot be reached.

The JSON documents can be built with the tJSONDoc components (tJSONDocOpen, tJSONDocOutput) or as String.

## Installation

Download the zip from the [releases](https://github.com/jlolling/talendcomp_tElasticSearch/releases) and unzip it into the user component folder of Talend Studio or Talaxie. The component is in the palette under **ElasticSearch**. Since version 5.0 the components need Java 17 (Talend 8 or Talaxie).

## Basic settings

The column *Input* names the kind of field:

| Input | Meaning |
|---|---|
| **Java code** (type) | Text field. The content is put into the generated job code as a Java expression of the given type: text in double quotes (`"products"`), numbers without. Context variables, `globalMap` values and method calls are possible. |
| **Check box** | On or off. Fixed when the job code is generated. |
| **Schema** | Columns of the input flow. |

Some fields are only visible under the conditions given in their description.

| Setting (UI label) | Internal name | Input | Required | Default | Description |
|---|---|---|---|---|---|
| Schema | `SCHEMA` | Schema | | fixed | See [Schema](#schema). |
| Server Nodes | `NODES` | Java code (String) | yes | `"host1:9200;host2:9200"` | The Elasticsearch nodes as `host:port`, separated by `;`, `,` or `\|`. Without port `9200` is used. Give only host and port, no `http://`: the protocol comes from *Use encrypted connection*. |
| Use encrypted connection | `ENCRYPTED` | Check box | | off | On: HTTPS. Off: HTTP. |
| Certificate file (\*.crt) | `CERTIFICATE_FILE` | Java code (String, file path) | | – | Only with *Use encrypted connection*. The CA certificate (X.509, file name must end with `.crt`) the server certificate is checked against, for example the `http_ca.crt` of a self-managed Elasticsearch 8. Empty: the trust store of the Java runtime is used. |
| Use authentication | `USE_AUTHENTICATION` | Check box | | off | On: every request is sent with authentication. |
| Authentication method | `AUTHENTICATION_METHOD` | List | | User and password (Basic) | Only with *Use authentication*. *User and password (Basic)*: HTTP Basic authentication. *API key*: header `Authorization: ApiKey ...` (since 5.0). |
| User | `USER` | Java code (String) | yes | – | Only with *Use authentication* and *User and password*. If the expression results in an empty value, the requests are sent without authentication. |
| Password | `PASSWORD` | Java code (String) | yes | – | Only with *Use authentication* and *User and password*. The job fails at the start if the user is set and the password is empty. |
| API key (encoded) | `API_KEY` | Java code (String) | yes | – | Only with *Use authentication* and *API key*. The encoded API key: the value `encoded` that Elasticsearch returns when the key is created (`POST /_security/api_key`), or Base64 of `id:api_key`. Empty: no authentication. |
| Index | `INDEX` | Java code (String) | yes | – | The index (or alias, or data stream) to write into. |
| Object Type (not used since Elasticsearch 7) | `OBJECT_TYPE` | Java code (String) | | – | Mapping types do not exist since Elasticsearch 7. The value only appears in error messages and can stay empty (since 5.0; before, an empty value failed the job). |
| Replace documents (instead of merging into existing ones) | `REPLACE_DOCUMENTS` | Check box | | off | Off: an existing document is merged with `json`. On: it is replaced completely (since 5.0). See [Index, update and delete](#index-update-and-delete). |

## Advanced settings

| Setting (UI label) | Internal name | Input | Default | Description |
|---|---|---|---|---|
| Timeout in s | `TIMEOUT_IN_SEC` | Java code (Integer) | `10` | Connect and read timeout per bulk request in seconds (since 5.0; before fixed 10 s). Empty or 0: 10 s. Raise it for large batches or a busy cluster. |
| Batch Size | `BATCH_SIZE` | Java code (Integer) | `1000` | Number of documents per bulk request. Must be greater than 0. Empty means 1000. Elasticsearch recommends bulk requests of a few MB; reduce the size for large documents. |

## Schema

The schema is fixed:

| Column | Type | Description |
|---|---|---|
| `key` | Object | Id of the document (`_id`), converted with `String.valueOf`. Must not be `null`. |
| `json` | Object | The document: a String with JSON, a Jackson `JsonNode` (tJSONDoc components) or any object whose `toString()` returns JSON. Must not be `null` unless `delete` is true. |
| `delete` | boolean | `true`: delete the document with this id. `false`: write the document. |

## Index, update and delete

- **Write, default** (`delete` false, *Replace documents* off): an update with `doc` and `upsert`. If no document with this id exists, it is created with `json`. If it exists, `json` is **merged** into it: fields in `json` are replaced, fields that are only in the stored document stay.
- **Write with *Replace documents*** (`delete` false): an index operation. The document is created or **replaced completely** by `json`; fields that are not in `json` are removed. Errors of these documents have the operation `index`.
- **Delete** (`delete` true): deletes the document. A missing document is no error.
- The order of the rows is kept within a bulk request, so a delete followed by a write of the same id gives the new document.

## Batches and error handling

- When Elasticsearch reports failed documents in a bulk response (for example a mapping error), the component collects them and **fails** after this bulk request with the message `Bulk request for index: ... failed:` and one line per failed document. Documents of earlier bulk requests and the successful documents of this one are written. Use [tElasticSearchIndexErrors](tElasticSearchIndexErrors.md) with *OnSubjobError* to get the failed documents as rows.
- A row with an empty `key`, or with an empty `json` for a write, fails the job at once (`Add document failed: Add document for upsert failed: Key cannot be null`).
- The job also fails when no node can be reached (`Bulk request failed: execute bulk request to servers: ... failed: ...`).
- The return values are set at the end also when the last bulk request failed (since 5.0).

## Return values

| Return value | Type | Availability | Description |
|---|---|---|---|
| `NB_LINE` | Integer | after | Number of documents added (written and deleted), including failed ones. |
| `NB_LINE_INDEXED` | Integer | after | Number of documents added for writing. |
| `NB_LINE_DELETED` | Integer | after | Number of documents added for deleting. |
| `ERROR_MESSAGE` | String | after | Message if the client setup or a bulk request failed. |

## Scenario

A load test job: tRowGenerator creates the values, tJSONDocOpen and tJSONDocOutput build a JSON document per row, and tMap puts the document into the column `json`.

![Job design](tElasticSearchIndexOutput_demo_job_design.png)

The tRowGenerator settings:

![tRowGenerator](tElasticSearchIndexOutput_demo_job_row_gen_settings.png)

The tJSONDocOutput settings. tJSONDocOpen only creates the document and does not change the flow:

![tJSONDocOutput](tElasticSearchIndexOutput_demo_job_jsondoc_settings.png)

The tMap puts the document into the flow:

![tMap](tElasticSearchIndexOutput_demo_job_tMap_settings.png)

The settings of tElasticSearchIndexOutput:

![tElasticSearchIndexOutput](tElasticSearchIndexOutput_demo_job_basic_settings.png)

With [tElasticSearchIndexErrors](tElasticSearchIndexErrors.md) the failed documents can be written into a log or table.

## Known limitations

- Only write (merge or replace) and delete; no `create` (fail if the document exists), no routing, pipelines or versions per document.
- Elasticsearch 9 does not accept the compatibility mode of the 7.17 client any more; use the component with Elasticsearch 7 or 8.
- No retries; a bulk request is not repeated.
- Only CA certificates as `.crt` file, no client certificates.

## Troubleshooting

| Message or symptom | Cause and solution |
|---|---|
| `Setup ElasticSearch client failed: No hosts defined!` | *Server Nodes* is empty. |
| `Initialize Requests failed: index cannot be null or empty` | *Index* is empty. |
| `Bulk request for index: products failed: Bulk request failed: update> Id: 4711 failed: ElasticsearchException[... type=mapper_parsing_exception ...]` | A field of the document does not fit the mapping of the index. Fix the document or the mapping. |
| `... failed: Failed to parse info response` / `The client is unable to verify that the server is Elasticsearch` | The server is no Elasticsearch 7 or 8, or a proxy in between changes the response of `GET /`. |
| `... security_exception ... unauthorized` | Wrong user or password, or the user lacks the privileges `index`/`delete` (or `write`) on the index. |
| `... io-error ... timeout` / `SocketTimeoutException` | The bulk request took longer than *Timeout in s*: raise it or reduce *Batch Size*. |
| Fields that are not in the new document are still in the index | Documents are merged by default; switch on *Replace documents*, see [Index, update and delete](#index-update-and-delete). |
