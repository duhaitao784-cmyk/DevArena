# Build from the repository root. Compose selects the final stage for each service.
FROM eclipse-temurin:21-jdk-noble AS maven-base
# Without unzip, mvnw switches to a tarball. The pinned distribution checksum is for the ZIP.
RUN apt-get update && apt-get install -y --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*

FROM maven-base AS server-build
WORKDIR /build/dev-arena-server
COPY dev-arena-server/mvnw dev-arena-server/pom.xml ./
COPY dev-arena-server/.mvn/ .mvn/
COPY dev-arena-server/src/main/ src/main/
COPY dev-arena-scenarios/ ../dev-arena-scenarios/
RUN --mount=type=cache,target=/root/.m2 \
    sh ./mvnw -B -ntp --ignore-transitive-repositories -Dmaven.test.skip=true package

FROM maven-base AS starter-build
WORKDIR /build/study-room-starter
COPY dev-arena-starters/study-room-starter/ ./
RUN --mount=type=cache,target=/root/.m2 \
    sh ./mvnw -B -ntp --ignore-transitive-repositories -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jdk-noble AS learner-build
WORKDIR /build
COPY dev-arena-examples/learner-app/LearnerApp.java .
RUN javac -encoding UTF-8 -d classes LearnerApp.java

FROM node:24-bookworm-slim AS web-build
WORKDIR /build/dev-arena-web
COPY dev-arena-web/package*.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-fund --no-audit
COPY dev-arena-examples/web-client/ ../dev-arena-examples/web-client/
COPY dev-arena-scenarios/ ../dev-arena-scenarios/
COPY dev-arena-web/ ./
ARG WORKBENCH_MODE=compose
RUN npm run build -- --mode "$WORKBENCH_MODE"

FROM eclipse-temurin:21-jre-noble AS runtime
WORKDIR /app
USER 10001:10001

FROM runtime AS server
COPY --from=server-build /build/dev-arena-server/target/dev-arena-server-*.jar server.jar
ENTRYPOINT ["java", "-jar", "server.jar"]

FROM runtime AS learner
COPY --from=learner-build /build/classes/ ./
ENTRYPOINT ["java", "LearnerApp"]

FROM runtime AS starter
COPY --from=starter-build /build/study-room-starter/target/study-room-starter-*.jar starter.jar
ENTRYPOINT ["java", "-jar", "starter.jar"]

FROM nginx:1.31 AS web
COPY deploy/demo/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=web-build /build/dev-arena-web/dist/ /usr/share/nginx/html/
