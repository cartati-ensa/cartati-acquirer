# CFL-28 — image de discovery-service (socle du prof).
# Build depuis le dossier socle/ :  docker build -f socle/discovery-service/Dockerfile -t discovery-service:local socle
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
# Dépendances d'abord (cache Docker) : le pom change moins souvent que le code
COPY pom.xml .
COPY discovery-service/pom.xml discovery-service/
COPY gateway-service/pom.xml gateway-service/
COPY user-service/pom.xml user-service/
RUN mvn -B -q -pl discovery-service -am dependency:go-offline
COPY . .
RUN mvn -B -q -pl discovery-service -am package -DskipTests && cp discovery-service/target/discovery-service-*.jar /app/app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd -r -u 1001 app
COPY --from=build /app/app.jar app.jar
USER app
EXPOSE 8761
# La JVM se cale sur la mémoire du conteneur (mem_limit dans le docker-compose)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "app.jar"]
