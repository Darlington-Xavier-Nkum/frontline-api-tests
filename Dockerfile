FROM maven:3.9.11-eclipse-temurin-21

WORKDIR /tests
COPY pom.xml .
COPY src/test src/test

ENTRYPOINT ["mvn", "-B", "-ntp", "test"]
