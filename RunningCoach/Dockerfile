# Running Coach as a container. Build: docker compose --profile app up -d --build (see README.md, "Run in Docker").

# Build stage: builds the Spring Boot jar with the Gradle wrapper. The tests are not run here; they need Docker
# (Testcontainers) and run with ./gradlew test on the host.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
# Downloads Gradle and the dependencies in their own layer, so a code change does not download them again.
RUN sh ./gradlew --no-daemon --quiet dependencies > /dev/null
COPY src src
RUN sh ./gradlew --no-daemon --quiet bootJar \
    && cp "$(ls build/libs/*.jar | grep -v -- '-plain.jar')" /build/app.jar

# Runtime stage: only the JRE and the jar, run as a non-root user.
FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home runningcoach
WORKDIR /app
COPY --from=build --chown=runningcoach /build/app.jar app.jar
USER runningcoach
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
