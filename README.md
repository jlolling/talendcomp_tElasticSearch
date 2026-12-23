# Talend components for Elasticsearch

Components to write documents into Elasticsearch and to send any request to it. They use the HTTP API of Elasticsearch with client-side load balancing over several nodes, HTTPS, and authentication with user and password or API key.

| Component | Purpose | Documentation |
|---|---|---|
| tElasticSearchIndexOutput | Writes JSON documents into an index with bulk requests (merge into or replace an existing document) and deletes documents. | [tElasticSearchIndexOutput](doc/tElasticSearchIndexOutput.md) |
| tElasticSearchIndexErrors | Returns the documents tElasticSearchIndexOutput could not write, with the error of the server. | [tElasticSearchIndexErrors](doc/tElasticSearchIndexErrors.md) |
| tElasticSearchRequest | Sends any request (search, read, write, administration) and returns status code and response body. | [tElasticSearchRequest](doc/tElasticSearchRequest.md) |

![Writing documents and reading the failed ones](doc/tElasticSearchIndexOutput_demo_job_design_with_error_return.png)

## Compatibility

The components work with Talend Studio and with [Talaxie](https://talaxie.github.io/) ([talaxie.deilink.fr](https://talaxie.deilink.fr)), the open source alternative to Talend Studio, and with Elasticsearch 7 and 8.
Since version 5.0 the components are built for Java 17 and therefore need a Studio and job runtime with Java 17 (Talend 8 or Talaxie).

Please download the components ONLY from the Releases section on the right side of this overview page.

## Build and tests

```bash
mvn clean install       # test, assemble the components into target/components
```

The tests need no Elasticsearch: `FakeElasticServer` answers like Elasticsearch on a local port.

- `TestIndexOutput`, `TestRequestExecuter`: the library.
- `TestTemplates`: translates and compiles the javajet templates and generates them with the default settings ([mock-talend-javajet](https://github.com/jlolling/mock-talend-javajet)).
- `TestTemplatesGenerated`: generates the job code from the real templates, compiles and runs it against the fake server.

For manual tests in Talend Studio or Talaxie, [docker/elasticsearch7/docker-compose.yml](docker/elasticsearch7/docker-compose.yml) starts an Elasticsearch 7 on `localhost:9200` (user `elastic`, password `changeme`, security on for Basic authentication and API keys):

```bash
docker compose -f docker/elasticsearch7/docker-compose.yml up -d     # start
docker compose -f docker/elasticsearch7/docker-compose.yml down -v   # stop and delete the data
```
