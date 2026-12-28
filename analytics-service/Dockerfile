FROM maven:3.9.12-eclipse-temurin-21 AS build
WORKDIR /build
COPY analytics-service/pom.xml ./pom.xml
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -B -ntp -Dmaven.wagon.http.retryHandler.count=5 dependency:go-offline
COPY analytics-service/src ./src
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -B -ntp -Dmaven.wagon.http.retryHandler.count=5 package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /build/target/analytics-service-0.0.1-SNAPSHOT.jar app.jar
USER 10001:10001
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
