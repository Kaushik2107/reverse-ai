# syntax=docker/dockerfile:1
FROM grafana/k6@sha256:3d8e5c7f1d53ec59408c2ffbd9943602a0985ffcbd4a2430ec00f3ffca89796e AS k6
FROM eclipse-temurin@sha256:83177670e43c17769a5402a60601545318e45e63adf634fb5022340e516cded4 AS build
ADD --checksum=sha256:2de8fb0ea3128cf57d070602a2aa05821647943e1e09bd36f29eb1f7b2bd935d https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.10.3/apache-maven-3.10.3-bin.zip /tmp/maven.zip
RUN mkdir -p /opt/maven && cd /opt/maven && jar xf /tmp/maven.zip
WORKDIR /src
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 sh /opt/maven/apache-maven-3.10.3/bin/mvn -B verify org.pitest:pitest-maven:1.31.1:mutationCoverage dependency:copy -Dartifact=org.jacoco:org.jacoco.agent:0.8.16:jar:runtime -DoutputDirectory=/tools
RUN --mount=type=cache,target=/root/.m2 sh /opt/maven/apache-maven-3.10.3/bin/mvn -B dependency:copy -Dartifact=org.jacoco:org.jacoco.cli:0.8.16:jar:nodeps -DoutputDirectory=/tools

FROM eclipse-temurin@sha256:83177670e43c17769a5402a60601545318e45e63adf634fb5022340e516cded4 AS qa
WORKDIR /app
LABEL ai.reverse.fixture="booking-qa-v1" ai.reverse.policy="trusted-fixture-v1"
COPY --from=build /src/target/booking-qa-1.0.0.jar /app/fixture.jar
COPY --from=build /src/target/classes/ai/reverse/fixture/SeatLedger.class /app/SeatLedger.class
COPY --from=build /src/src/main/java /app/source
COPY --from=build /src/target/pit-reports/mutations.xml /app/mutations.xml
COPY --from=build /tools/org.jacoco.agent-0.8.16-runtime.jar /app/jacocoagent.jar
COPY --from=build /tools/org.jacoco.cli-0.8.16-nodeps.jar /app/jacococli.jar
COPY --from=k6 /usr/bin/k6 /usr/bin/k6
COPY run.sh load.js /probe/
USER 10001:10001
ENTRYPOINT ["java","-Xmx128m","-jar","/app/fixture.jar"]
