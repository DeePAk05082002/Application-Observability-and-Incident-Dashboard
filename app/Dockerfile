# Build stage: produces both gateway and inventory jars; MODULE selects the runtime artifact.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
ARG MODULE=gateway
RUN mvn -B -ntp -DskipTests -pl "${MODULE}" -am package

# Runtime stage
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
ARG MODULE=gateway
COPY --from=build "/workspace/${MODULE}/target/obs-${MODULE}-0.1.0.jar" /app/app.jar
USER app
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
