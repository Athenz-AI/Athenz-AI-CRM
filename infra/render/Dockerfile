FROM node:24-bookworm-slim AS frontend
WORKDIR /source/apps/web
COPY apps/web/package*.json ./
RUN npm ci
COPY apps/web/ ./
RUN npm run build

FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /source/apps/api
COPY apps/api/ ./
COPY --from=frontend /source/apps/web/dist /source/apps/web/dist
RUN ./mvnw -B -ntp -Pbundle -DskipTests package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends nginx gettext-base && rm -rf /var/lib/apt/lists/*
WORKDIR /opt/athenz
COPY --from=build /source/apps/api/target/crm-*.jar crm.jar
COPY infra/render/nginx.conf.template infra/render/start.sh ./
CMD ["bash", "/opt/athenz/start.sh"]
