# CFL-28 — build depuis la racine du dépôt :  docker build -f merchant-service/Dockerfile -t merchant-service:local .
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY merchant-service/pom.xml merchant-service/
RUN mvn -B -q -pl merchant-service -am dependency:go-offline
COPY . .
RUN mvn -B -q -pl merchant-service -am package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd -r -u 1001 app
COPY --from=build /app/merchant-service/target/merchant-service.jar app.jar
USER app
EXPOSE 8082
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "app.jar"]
