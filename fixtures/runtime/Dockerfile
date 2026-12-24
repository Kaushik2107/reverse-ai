# syntax=docker/dockerfile:1
FROM eclipse-temurin@sha256:83177670e43c17769a5402a60601545318e45e63adf634fb5022340e516cded4 AS build
ADD --checksum=sha256:2de8fb0ea3128cf57d070602a2aa05821647943e1e09bd36f29eb1f7b2bd935d https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.10.3/apache-maven-3.10.3-bin.zip /tmp/maven.zip
RUN mkdir -p /opt/maven && cd /opt/maven && jar xf /tmp/maven.zip
WORKDIR /src
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 sh /opt/maven/apache-maven-3.10.3/bin/mvn -B -DskipTests package

FROM eclipse-temurin@sha256:83177670e43c17769a5402a60601545318e45e63adf634fb5022340e516cded4 AS fixture
LABEL ai.reverse.fixture="booking-v1" ai.reverse.policy="trusted-fixture-v1"
WORKDIR /app
COPY --from=build /src/target/booking-runtime-1.0.0.jar /app/fixture.jar
COPY --from=build /src/target/classes/META-INF/sbom/application.cdx.json /app/bom.json
USER 10001:10001
ENTRYPOINT ["java","-Xmx128m","-Duser.timezone=UTC","-jar","/app/fixture.jar"]

FROM aquasec/trivy@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36 AS advisory
ENV TRIVY_CACHE_DIR=/trivy-cache
RUN trivy image --download-db-only --quiet && chmod -R a+rX /trivy-cache
COPY --from=build /src/target/classes/META-INF/sbom/application.cdx.json /target/bom.json
COPY advisory.sh /probe/advisory.sh
USER 10001:10001
LABEL ai.reverse.fixture="booking-advisory-v1" ai.reverse.policy="trusted-fixture-v1"
ENTRYPOINT ["/bin/sh","/probe/advisory.sh"]
