# Mesma versao do Wrapper, ja instalada: evita baixar a distribuicao a cada build.
FROM maven:3.9.16-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
RUN mvn -B -q -DskipTests package
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 gateway
USER 10001
COPY --from=build /workspace/target/api-gateway-*.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
