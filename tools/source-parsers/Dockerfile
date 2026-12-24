# syntax=docker/dockerfile:1
FROM python@sha256:f21c0d5a44c56805654c15abccc1b2fd576c8d93aca0a3f74b4aba2dc92510e2 AS python
FROM node@sha256:57701ab7c5e907b8a28c043c4ae5dad66156fc2016bc05602f07d688cf2c0202
COPY --from=python /usr/local /usr/local
WORKDIR /parser
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts
COPY parser.mjs parser.test.mjs python_parser.py worker.mjs ./
RUN npm test && python3.14 -I -c "import ast, json, tokenize; assert ast.parse('def example():\n return 1 / 0').body"
LABEL ai.reverse.tool="source-parsers-v1"
USER 10001:10001
ENTRYPOINT ["node","/parser/worker.mjs"]
