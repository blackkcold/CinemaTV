FROM node:26-alpine
ENV BFF_HOST=0.0.0.0
WORKDIR /app
COPY package.json server.mjs catalog.mjs douban-provider.mjs douban-parser.mjs ./
RUN addgroup -S cinema && adduser -S cinema -G cinema
USER cinema
EXPOSE 8787
CMD ["node", "server.mjs"]
