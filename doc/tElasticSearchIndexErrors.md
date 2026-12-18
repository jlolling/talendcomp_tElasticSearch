# tElasticSearchIndexErrors

Talend component that returns the documents [tElasticSearchIndexOutput](tElasticSearchIndexOutput.md) could not write (index or delete) into Elasticsearch, with the error message of the server.

> **Applies to:** component version 5.0 (`pom.xml`), code state December 2026.
> **Related components:** [tElasticSearchIndexOutput](tElasticSearchIndexOutput.md), [tElasticSearchRequest](tElasticSearchRequest.md).

## Contents

1. [How it works](#how-it-works)
2. [Basic settings](#basic-settings)
3. [Schema](#schema)
4. [Return values](#return-values)
5. [Scenario](#scenario)
6. [Known limitations](#known-limitations)

## How it works

When a bulk request of tElasticSearchIndexOutput contains failed documents, tElasticSearchIndexOutput collects them and then fails the subjob. tElasticSearchIndexErrors is connected with **OnSubjobError** (or *OnComponentError*) to that subjob, reads the collected errors from the chosen tElasticSearchIndexOutput and sends one row per failed document into its output flow.

The component brings no own libraries: it needs a tElasticSearchIndexOutput in the same job, and it must run after it. Otherwise the job fails with `The component ... is not initialized`.

## Basic settings

The column *Input* names the kind of field:

| Input | Meaning |
|---|---|
| **Component** | A component of the job. |
| **Check box** | On or off. Fixed when the job code is generated. |
| **Schema** | Columns of the output flow. |

| Setting (UI label) | Internal name | Input | Required | Default | Description |
|---|---|---|---|---|---|
| Elastic Search Component | `ELASTIC_COMPONENT` | Component (tElasticSearchIndexOutput) | yes | – | The tElasticSearchIndexOutput whose errors are returned. |
| Schema | `SCHEMA` | Schema | | fixed | See [Schema](#schema). |
| Clear errors after reading | `CLEAR_ERRORS` | Check box | | off | On: the errors are removed from tElasticSearchIndexOutput after they were returned, so a second tElasticSearchIndexErrors does not return them again. |

## Schema

| Column | Type | Description |
|---|---|---|
| `key` | Object | Id of the document (`_id`). |
| `operation` | String | `update` (write with merge), `index` (write with *Replace documents*) or `delete`. |
| `failure_message` | String | Error of the server, for example `ElasticsearchException[Elasticsearch exception [type=mapper_parsing_exception, reason=failed to parse field [price] of type [float] ...]]`. |

The schema is read-only. The component can also be used without output flow, only for its return values (before 5.0 the generated code did not compile in this case).

## Return values

| Return value | Type | Availability | Description |
|---|---|---|---|
| `COUNT_ERRORS` | Integer | flow | Number of failed documents collected by tElasticSearchIndexOutput. |
| `NB_LINE` | Integer | after | Number of rows sent into the output flow (0 without output flow). |

## Scenario

The documents are built from a tRowGenerator with tJSONDocOpen, tJSONDocOutput and a tMap and written by tElasticSearchIndexOutput_2. If documents fail, the subjob fails, and *OnSubjobError* starts tElasticSearchIndexErrors_1, which writes the failed documents to tLogRow.

![Errors of the index output](tElasticSearchIndexOutput_demo_job_design_with_error_return.png)

## Known limitations

- Only the failed documents of the batch that failed are returned: tElasticSearchIndexOutput stops after the first bulk request with failures. The documents of earlier batches are written, the documents after it are not sent.
- Errors of the request itself (server not reachable, authentication) are no document errors; they are in `ERROR_MESSAGE` of tElasticSearchIndexOutput.
