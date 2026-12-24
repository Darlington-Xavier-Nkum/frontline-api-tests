# Frontline API tests

- [Test plan](TEST-PLAN.md) · [API contract](src/test/resources/openapi.json)
- 36 JUnit tests covering 13 operations and 33 documented method and status combinations.
- [Sample Allure report](sample-allure-report.html) from the live run against [API revision d8363cd](https://github.com/Darlington-Xavier-Nkum/spring-web-b-frontline-tickets/commit/d8363cd1d531959a2fcb39feec76fb6803757764). Download the HTML file and open it in a browser.

## Tools and deliverables

| Purpose | Tool | Project files |
| --- | --- | --- |
| HTTP tests | Java 21, Maven 3.9, REST Assured 6.0.1, JUnit 5.13.4 | [Test suite](src/test/java/com/frontline/), [dependencies](pom.xml) |
| Response checks | networknt JSON Schema Validator 1.5.9, Jackson 2.19.2 | [OpenAPI filter](src/test/java/com/frontline/OpenApiContract.java) |
| Purchase walkthrough | Postman, Newman 6.2.1 | [Collection](postman/Frontline.postman_collection.json) |
| Automated runs | Docker, GitHub Actions | [Dockerfile](Dockerfile), [workflow](.github/workflows/api-tests.yml) |
| Results | Allure CLI 2.34.1 | `frontline-results` artifact |

- Node.js and npm required for the Newman and Allure commands.

## Local run

- Clone the [Frontline API](https://github.com/Darlington-Xavier-Nkum/spring-web-b-frontline-tickets).
- In the API checkout, start a disposable database and server. Test data is discarded at shutdown.

```sh
mvn spring-boot:run "-Dspring-boot.run.arguments=--spring.datasource.url=jdbc:h2:mem:frontline"
```

- Wait for `http://localhost:8080/api/events` to respond.
- In a second terminal, run the following from the test repository.

```sh
mvn clean test
npx --yes allure-commandline@2.34.1 generate target/surefire-reports --single-file --clean -o target/allure-report
```

- Open `target/allure-report/index.html`. Select a failed test for its assertion and stack trace.
- For a different test server, pass `-DbaseUrl=http://localhost:9090` to Maven.
- In Postman, import the collection, set `baseUrl` and run all requests in order. IDs and the purchase key are saved during the run.

```sh
npx --yes newman@6.2.1 run postman/Frontline.postman_collection.json
```

## Docker

- Start with an empty `target/` directory so results from earlier runs are excluded.
- Build from the test repository with the API running on the host.

```sh
docker build -t frontline-tests .
```

- Docker Desktop with PowerShell

```powershell
docker run --rm -v "${PWD}/target:/tests/target" frontline-tests "-DbaseUrl=http://host.docker.internal:8080"
```

- Linux

```sh
docker run --rm --network host -v "$PWD/target:/tests/target" frontline-tests
```

## Pipeline

- Each push to this repository tests the API's current `main` branch. The API revision is logged at startup.
- The [workflow](.github/workflows/api-tests.yml) can also be started manually after an upstream change.
- In GitHub Actions, open the run and download `frontline-results`. Extract the archive and open `allure-report/index.html`.
- Surefire XML feeds Allure directly. Results are uploaded even after test failures. The Postman run is reported separately in the Newman step.

## Test rationale

- Fresh catalogue records isolate inventory changes. Returned IDs keep tests independent of seed data.
- Both receipt identity and stock counts are checked. A duplicate sale can otherwise be missed when the original receipt is replayed.
- A spare place distinguishes key conflicts from capacity conflicts.
- The baseline contract stays fixed while the API evolves. Review the upstream diff and required response fields before updating the snapshot.
- Each concurrency test sends two requests. One pair shares a key. The other uses distinct keys, and either buyer can win.
- Assertions cover documented fields and allow extra properties. Prices, event details and buyer references are checked against the submitted values.
