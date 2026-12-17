# Packages the jar that the Maven build produced; it does not build the app itself. Build the jar first:
#   ./mvnw package             (the pipeline: after the tests passed, so the image holds exactly the tested jar)
#   ./mvnw package -DskipTests (locally)
# then: docker build .   or   docker compose up --build
FROM eclipse-temurin:17-jre-noble

RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app

WORKDIR /app
# Exactly one jar is expected in target/ (a clean build produces one). It stays owned by root: the app can read it
# but not change it.
COPY target/*.jar app.jar

# Not root.
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
