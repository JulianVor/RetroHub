"""Local PC preview and IP-filtered phone endpoint. No proxy trust."""
import os
import secrets
from argparse import ArgumentParser
from threading import Thread

import uvicorn
from fastapi import Response
from lan_test import create, private
from server.app import app


async def desktop(scope, receive, send):
    headers = dict(scope["headers"])
    if headers.get(b"host") != b"127.0.0.1:18767" or (not scope["path"].startswith(("/podcasts/art/","/podcasts/show/")) and scope["path"] not in ("/", "/menu", "/integrations", "/transit", "/podcasts", "/google/callback")):
        return await Response(status_code=403)(scope, receive, send)
    headers[b"x-retrohub-key"] = os.environ["RH_KEY"].encode()
    await app(dict(scope, headers=list(headers.items()), retrohub_local=True), receive, send)


if __name__ == "__main__":
    parser = ArgumentParser()
    parser.add_argument("pc", type=private)
    parser.add_argument("phone", type=private)
    args = parser.parse_args()
    os.environ["RH_KEY"] = secrets.token_hex(32)
    from server import connections, remember
    remember.restore(connections.sessions)
    opts = dict(access_log=False, proxy_headers=False, server_header=False,
                lifespan="off", limit_concurrency=8)
    ui = uvicorn.Server(uvicorn.Config(desktop, host="127.0.0.1", port=18767, **opts))
    Thread(target=ui.run, daemon=True).start()
    uvicorn.run(create(args.phone), host=args.pc, port=18766, **opts)
