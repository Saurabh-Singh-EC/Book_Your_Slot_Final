FROM eclipse-temurin:17-jre-ubi10-minimal

ARG JAR_FILE=target/BookYourSlot-0.0.1-SNAPSHOT.jar

COPY ${JAR_FILE} /app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app.jar"]