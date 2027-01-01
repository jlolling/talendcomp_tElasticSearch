# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Talend components to send requests to Elasticsearch and index JSON documents.
User-facing behaviour and parameters are described in one manual per component, `doc/<Component>.md` (linked from `README.md`, which only gives the overview); keep them in step with parameter or behaviour changes.

## Build

```bash
mvn clean install                      # test, assemble component(s), copy them to ${custom_component_folder}
mvn test -Dtest=SomeTest#someMethod   # single test class or method
```

Java 17 (`<release>17</release>`); `cimt-talendcomp-maven-plugin` 5.2.1: the components are assembled in the phase `install`, `mvn package` only builds the jar. `custom_component_folder` is defined in `~/.m2/settings.xml`.

## Structure

- `src/main/java` (`de.jlo.talendcomp.elasticsearch`): the runtime library. Generated job code calls these classes by fully qualified name.
- `src/main/components/<Name>/`: `<Name>_java.xml` (descriptor), `*.javajet` (code-generation templates), `<Name>_messages.properties` (labels, `LONG_NAME` required) and the icon. A parameter change usually touches all three plus the library.
- Components: tElasticSearchRequest, tElasticSearchIndexOutput, tElasticSearchIndexErrors. Each has its own plugin `<execution>` in `pom.xml`.
  Only tElasticSearchRequest, tElasticSearchIndexOutput bundle the jars; the others set `noJars` and need a jar-bundling component in the same job.
- Tests need no Elasticsearch: `FakeElasticServer` (test sources) answers `GET /` (the client checks the product header and version), `/_bulk` (ids starting with `fail` fail) and any other request with a configurable status and body, and records the requests. `TestIndexOutput`, `TestRequestExecuter` (library), `TestTemplates` (all templates generate with defaults), `TestTemplatesGenerated` (job code generated from the real templates with mock-talend-javajet, compiled and run against the fake server; add a case here when changing the javajet files).
- Manual tests against a real cluster: `docker/elasticsearch7/docker-compose.yml` (Elasticsearch 7.17, `localhost:9200`, user `elastic`/`changeme`, security on). The unit tests do not use it.
- Client: Elasticsearch High Level REST Client 7.17 in compatibility mode (Elasticsearch 7 and 8); Jackson versions are aligned by the `jackson-bom` import.
- Generated at `install`, do not hand-edit: the `<IMPORTS>` block and HEADER `VERSION`/`RELEASE_DATE` in `_java.xml`, and jars in the component folders. Bump the version in `pom.xml`.
