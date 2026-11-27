# Build on the JDK, run on the JRE as a non-root user; the jar is split into layers so a code
# change rebuilds only the application layer.
#
# messages-schema is published (GitHub Packages, version 0.1.0). To build against the sibling checkout instead,
# for example to try an unpublished change, use
#   docker build --build-context messages-schema=../messages-schema -t calcount-nutrition-worker:dev .
# Without that flag the stage below is empty and Gradle resolves the published artifact from GitHub
# Packages instead (pass a token: --secret id=github_token,env=GITHUB_TOKEN).
FROM scratch AS messages-schema

FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS build
WORKDIR /build/worker
COPY --from=messages-schema / /build/messages-schema
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN --mount=type=secret,id=github_token \
    GITHUB_ACTOR=ci GITHUB_TOKEN="$(cat /run/secrets/github_token 2>/dev/null || true)" \
    ./gradlew --no-daemon --console=plain dependencies > /dev/null
COPY src src
RUN --mount=type=secret,id=github_token \
    GITHUB_ACTOR=ci GITHUB_TOKEN="$(cat /run/secrets/github_token 2>/dev/null || true)" \
    ./gradlew --no-daemon --console=plain bootJar -x test \
 && java -Djarmode=tools -jar build/libs/app.jar extract --layers --destination /layers

FROM eclipse-temurin:25-jre
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app --no-create-home app
WORKDIR /app
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
