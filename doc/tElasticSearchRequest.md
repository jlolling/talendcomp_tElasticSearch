# tElasticSearchRequest

Talend component to send any HTTP request to Elasticsearch: searches, reading or writing single documents, index administration, cluster information. The response body and the HTTP status code go into the output flow.

> **Applies to:** component version 5.0 (`pom.xml`), code state December 2026.
> **Related components:** [tElasticSearchIndexOutput](tElasticSearchIndexOutput.md) writes many documents with bulk requests, [tElasticSearchIndexErrors](tElasticSearchIndexErrors.md) returns its failed documents.

## Contents

1. [How it works](#how-it-works)
2. [Installation](#installation)
3. [Basic settings](#basic-settings)
4. [Advanced settings](#advanced-settings)
5. [Schema](#schema)
6. [Request payload](#request-payload)
7. [Response and error handling](#response-and-error-handling)
8. [Return values](#return-values)
9. [Scenarios](#scenarios)
10. [Known limitations](#known-limitations)
11. [Troubleshooting](#troubleshooting)

## How it works

The component uses the Elasticsearch low level REST client. It sends the request to one of the configured server nodes; the client distributes the requests over all nodes (round robin) and tries the next node if one cannot be reached.

- **As start component** (no input flow) it sends one request, for example triggered by *OnSubjobOk* or inside an iteration.
- **With an input flow** it sends one request per input row. Settings can use the columns of the row (`"/products/_doc/" + row1.id`), and the payload can come from an input column.

Every request produces one output row with `statusCode` and `body`. Input columns with the same name as an output column are copied into the output row, so the response can be processed together with data of the request.

## Installation

Download the zip from the [releases](https://github.com/jlolling/talendcomp_tElasticSearch/releases) and unzip it into the user component folder of Talend Studio or Talaxie. The component is in the palette under **ElasticSearch**. Since version 5.0 the components need Java 17 (Talend 8 or Talaxie).

## Basic settings

The column *Input* names the kind of field:

| Input | Meaning |
|---|---|
| **Java code** (type) | Text field. The content is put into the generated job code as a Java expression of the given type: text in double quotes (`"/products/_search"`). Context variables, `globalMap` values, columns of the input row and method calls are possible. |
| **Check box** | On or off. |
| **List** | A fixed selection. |
| **Column** | A column of the input flow. |
| **Table** | Rows with own columns; every cell is Java code. |
| **Schema** | Columns of the output flow. |

Check boxes, lists and the schema are fixed when the job code is generated and cannot be set by a context variable. Some fields are only visible under the conditions given in their description.

| Setting (UI label) | Internal name | Input | Required | Default | Description |
|---|---|---|---|---|---|
| Server Nodes | `NODES` | Java code (String) | yes | `"host1:9200;host2:9200"` | The Elasticsearch nodes as `host:port`, separated by `;`, `,` or `\|`. Without port `9200` is used. Give only host and port, no `http://`: the protocol comes from *Use encrypted connection*. |
| Use encrypted connection | `ENCRYPTED` | Check box | | off | On: HTTPS. Off: HTTP. |
| Certificate file (\*.crt) | `CERTIFICATE_FILE` | Java code (String, file path) | | – | Only with *Use encrypted connection*. The CA certificate (X.509, file name must end with `.crt`) the server certificate is checked against, for example the `http_ca.crt` of a self-managed Elasticsearch 8. Empty: the trust store of the Java runtime is used. |
| Use authentication | `USE_AUTHENTICATION` | Check box | | off | On: every request is sent with authentication. |
| Authentication method | `AUTHENTICATION_METHOD` | List | | User and password (Basic) | Only with *Use authentication*. *User and password (Basic)*: HTTP Basic authentication. *API key*: header `Authorization: ApiKey ...` (since 5.0). |
| User | `USER` | Java code (String) | yes | – | Only with *Use authentication* and *User and password*. If the expression results in an empty value, the requests are sent without authentication. |
| Password | `PASSWORD` | Java code (String) | yes | – | Only with *Use authentication* and *User and password*. The job fails at the start if the user is set and the password is empty. |
| API key (encoded) | `API_KEY` | Java code (String) | yes | – | Only with *Use authentication* and *API key*. The encoded API key: the value `encoded` that Elasticsearch returns when the key is created (`POST /_security/api_key`), or Base64 of `id:api_key`. Empty: no authentication. |
| Http Method | `METHOD` | List | | `GET` | `GET`, `POST`, `PUT` or `DELETE`. |
| Endpoint Path | `PATH` | Java code (String) | yes | – | The path of the endpoint, for example `"/products/_search"` or `"/products/_doc/" + row1.id`. Since 5.0 the leading `/` can be left out. |
| Query parameters | `QUERY` | Table (Name, Value) | | – | Parameters added to the URL, for example Name `"q"`, Value `"name:Jan"`. Values are URL encoded by the component. Rows with an empty name or value are skipped. Before 5.0 these parameters were not sent. |
| Setup the request payload from | `SETUP` | List | | Read from input flow column | Only with `POST` and `PUT`. *Read from input flow column*: the payload is the value of the column below. *Read from input field below as Java Code*: the payload is the field *Request payload*. |
| Request payload | `REQUEST_PAYLOAD_CONTENT` | Java code (String or JsonNode) | yes | `""` | Only with `POST`/`PUT` and *Read from input field*. The request body, see [Request payload](#request-payload). |
| Request payload input column | `REQUEST_PAYLOAD_INPUT_COLUMN` | Column | yes | – | Only with `POST`/`PUT` and *Read from input flow column*. The input column with the request body. Without input flow no payload is sent. |
| Schema | `SCHEMA` | Schema | | `statusCode`, `body` | See [Schema](#schema). |
| Die on error status (not 2xx) | `DIE_ON_ERROR_STATUS` | Check box | | off | On: a response status outside 200–299 fails the job with `Request failed: Status 404: <body>` (since 5.0). Off: the status and the body go into the output row, see [Response and error handling](#response-and-error-handling). |

## Advanced settings

| Setting (UI label) | Internal name | Input | Default | Description |
|---|---|---|---|---|
| Timeout in s | `TIMEOUT_IN_SEC` | Java code (Integer) | `10` | Connect and read timeout per request in seconds (since 5.0; before fixed 10 s). Empty or 0: 10 s. A request that takes longer fails with `... io-error ... timeout`. |

## Schema

| Column | Type | Description |
|---|---|---|
| `statusCode` | int | HTTP status code of the response. |
| `body` | String | Response body as it is (JSON for most endpoints). |

These two columns are read-only. Further columns can be added: they are filled with the input column of the same name. Parse the response with the tJSONDoc components (tJSONDocInput) or tExtractJSONFields.

## Request payload

Only `POST` and `PUT` send a payload. With `GET` and `DELETE` the payload settings are hidden and have no effect (since 5.0; before, a payload set earlier was still sent). For a search with a body use `POST /<index>/_search`.

The payload can be:

- a **String** with JSON, for example `"{\"query\":{\"match\":{\"name\":\"" + context.name + "\"}}}"`,
- a Jackson **JsonNode**, for example built with the tJSONDoc components,
- any other object: its `toString()` is sent.

It is sent as UTF-8. The request has the header `Content-Type: application/x-ndjson`, which Elasticsearch accepts for JSON and for the newline separated bulk format (`/_bulk`, `/_msearch`). A `null` payload sends a request without body.

## Response and error handling

- By default the component does **not** fail on an HTTP error status. A `404 Not Found` or a `400 Bad Request` ends up in the output row like a success: `statusCode` has the status, `body` the error document of Elasticsearch. Check the status in the following component (tMap filter, *Run if* with `STATUS_CODE`), or switch on *Die on error status*: then every status outside 200–299 fails the job, `STATUS_CODE` and `RESPONSE` are set before.
- Every 2xx status returns the response body unchanged. Up to 4.0 a status other than 200 (for example `201 Created` after creating a document) put the reason phrase in front of the body (`Created: {...}`).
- The job fails (and `ERROR_MESSAGE` is set) if the client cannot be set up (no node, unreadable certificate, missing password) or no node can be reached.
- Redirects are followed, responses may be compressed.

## Return values

| Return value | Type | Availability | Description |
|---|---|---|---|
| `NB_LINE` | Integer | after | Number of requests sent. |
| `STATUS_CODE` | Integer | after | HTTP status code of the last request. |
| `RESPONSE` | String | after | Response body of the last request. |
| `ERROR_MESSAGE` | String | after | Message if the client setup or a request failed. |

## Scenarios

### Scenario 1: Request with payload from an input column

A tFixedFlowInput provides the payload for a `POST` to `/product_matching/product/_mget`. The input column `payload` is chosen as *Request payload input column*. The output schema has the input columns `payload` and `yyy` in addition to `statusCode` and `body`; their values are copied from the input row.

![Payload from an input column](tElasticSearchRequest_demo_job_design_input_column.png)

### Scenario 2: Request with payload from the field

The component is started by *OnSubjobOk* and sends one request. The payload is written as Java expression in the field *Request payload*; the response appears in the output flow.

![Payload from the field](tElasticSearchRequest_demo_job_design_input_field.png)

## Known limitations

- No retries and no own HTTP headers. Authentication only with user and password or API key, no bearer tokens.
- `HEAD` and `PATCH` are not offered.
- Only CA certificates as `.crt` file, no client certificates, no key stores.
- The response is read completely into memory. For large result sets use the scroll or `search_after` API in several requests.

## Troubleshooting

| Message or symptom | Cause and solution |
|---|---|
| `Setup ElasticSearch client failed: No hosts defined!` | *Server Nodes* is empty. |
| `Setup ElasticSearch client failed: Password not set!` | *Use authentication* with a user but an empty password. |
| `Certificate file: ... cannot be read` / `Currently ony *.crt files are allowed.` | Check path and file name of the certificate. |
| `Request io-error: Connection refused` | No node reachable: host, port, firewall, HTTP vs. HTTPS. |
| `Request io-error: ... timeout` | The request took longer than *Timeout in s*. |
| `Request failed: Status ...` | *Die on error status* is on and the server answered with an error status; the body follows the status. |
| `statusCode` 401 | Wrong user or password, or *Use authentication* is off but the cluster needs it. |
| `statusCode` 403 | The user lacks the privilege for this endpoint or index. |
| `statusCode` 400 with `parsing_exception` or `x_content_parse_exception` | The payload is no valid JSON or does not fit the endpoint. |
| `statusCode` 400, `request body is required` | `POST`/`PUT` without payload: the payload column is `null` or *Setup the request payload from* points to the wrong source. |
