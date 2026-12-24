FROM python:3.13-slim
WORKDIR /app
COPY requirements.txt requirements-planner.txt ./
RUN pip install --no-cache-dir -r requirements.txt && mkdir /data && chown 10001:10001 /data
COPY server server
COPY planner/google.py planner/__init__.py planner/
USER 10001:10001
ENV RH_DB=/data/retrohub.sqlite PYTHONDONTWRITEBYTECODE=1
CMD ["uvicorn","server.app:app","--host","0.0.0.0","--port","8000","--no-access-log","--no-server-header","--no-proxy-headers","--limit-concurrency","24","--timeout-keep-alive","2","--h11-max-incomplete-event-size","4096"]
