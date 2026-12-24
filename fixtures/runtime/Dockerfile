# syntax=docker/dockerfile:1
FROM eclipse-temurin@sha256:83177670e43c17769a5402a60601545318e45e63adf634fb5022340e516cded4 AS build
ADD --checksum=sha256:2de8fb0ea3128cf57d070602a2aa05821647943e1e09bd36f29eb1f7b2bd935d https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.10.3/apache-maven-3.10.3-bin.zip /tmp/maven.zip
RUN mkdir -p /opt/maven && cd /opt/maven && jar xf /tmp/maven.zip
WORKDIR /src
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 sh /opt/maven/apache-maven-3.10.3/bin/mvn -B -DskipTests package

FROM eclipse-temurin@sha256:83177670e43c17769a5402a60601545318e45e63adf634fb5022340e516cded4
LABEL ai.reverse.fixture="booking-v1" ai.reverse.policy="trusted-fixture-v1"
WORKDIR /app
COPY --from=build /src/target/booking-runtime-1.0.0.jar /app/fixture.jar
USER 10001:10001
ENTRYPOINT ["java","-Xmx128m","-Duser.timezone=UTC","-jar","/app/fixture.jar"]
