# RadioZA server + web player in one image (docs/selfhost.md).
FROM node:22-alpine AS web
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY web/ ./
# The download page and the privacy policy describe radioza.lt, not your server.
RUN npm run build && rm -rf dist/android dist/privatumas dist/robots.txt

FROM golang:1.24-alpine AS server
WORKDIR /src
COPY server/ ./
ARG VERSION=selfhost
RUN CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -X main.version=$VERSION" -o /radioza ./cmd/radioza

FROM alpine:3
RUN apk add --no-cache ca-certificates && adduser -D -u 10001 radioza && mkdir /data && chown radioza /data
COPY --from=server /radioza /usr/local/bin/radioza
COPY --from=web /web/dist /web
ENV RADIOZA_ADDR=0.0.0.0:8090 RADIOZA_DATA=/data RADIOZA_WEB=/web RADIOZA_SERVE_WEB=1 RADIOZA_SITE=http://localhost:8090 RADIOZA_TZ=UTC
USER radioza
VOLUME /data
EXPOSE 8090
HEALTHCHECK CMD wget -qO- http://127.0.0.1:8090/v1/ping || exit 1
CMD ["radioza"]
