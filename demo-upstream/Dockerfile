FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /build
COPY demo-upstream/DemoUpstream.java .
RUN javac DemoUpstream.java

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /build/DemoUpstream.class ./
USER 10001:10001
EXPOSE 8090
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60.0", "DemoUpstream"]
