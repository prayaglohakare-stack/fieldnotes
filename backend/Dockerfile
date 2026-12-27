# Multi-stage build for FIELDNOTES Spring Boot 3.5 (Java 21) backend
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S fieldnotes && adduser -S fieldnotes -G fieldnotes
COPY --from=build /app/target/fieldnotes-backend-0.1.0.jar app.jar
USER fieldnotes
EXPOSE 8080
ENV SPRING_PROFILES_ACTIVE=docker
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
