# Packages the jar built by Maven (./mvnw package); it does not build the app itself.
FROM eclipse-temurin:21-jre-noble

RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app

WORKDIR /app
# Owned by root: the app can read the jar but not change it.
COPY target/*.jar app.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
