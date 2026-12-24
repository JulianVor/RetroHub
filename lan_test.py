"""Opt-in LAN test. Never expose the dashboard or forward arbitrary URLs."""
from argparse import ArgumentParser
from ipaddress import IPv4Address, IPv4Network

import uvicorn
from fastapi import FastAPI, Request, Response
from server.app import allowed, ping, weather_response
from server.device import receive
from starlette.concurrency import run_in_threadpool

ranges = [IPv4Network(s) for s in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")]


def private(value):
    addr = IPv4Address(value)
    if not any(addr in network for network in ranges):
        raise ValueError("Private WLAN-Adresse erforderlich")
    return str(addr)


def create(phone):
    app = FastAPI(openapi_url=None, redirect_slashes=False)

    @app.post("/v1/sync")
    async def sync(request: Request):
        if request.client.host != phone or request.url.query or not allowed():
            return Response(status_code=403)
        h=request.headers
        n=h.get("content-length","")
        if "transfer-encoding" in h or not n.isdigit() or len(n)>3 or not 29<=int(n)<=128:
            return Response(status_code=413)
        if h.get("content-type")!="application/octet-stream":
            return Response(status_code=415)
        result=await run_in_threadpool(receive,await request.body())
        if result is None:
            return Response(status_code=403)
        return Response(result,media_type="application/octet-stream",headers={"Cache-Control":"no-store"})

    @app.get("/v1/ping")
    @app.get("/v1/weather")
    def test(request: Request):
        if request.client.host != phone or request.url.query:
            return Response(status_code=403)
        if request.headers.get("content-length", "0") != "0" or "transfer-encoding" in request.headers:
            return Response(status_code=413)
        if not allowed():
            return Response(status_code=429)
        result = ping() if request.url.path == "/v1/ping" else weather_response(request.headers.get("x-retrohub-weather")=="2")
        result.headers["Cache-Control"] = "no-store"
        print(request.url.path, result.status_code, len(result.body))
        return result

    return app


if __name__ == "__main__":
    parser = ArgumentParser()
    parser.add_argument("pc", type=private)
    parser.add_argument("phone", type=private)
    args = parser.parse_args()
    print("Server im Handy: http://" + args.pc + ":18766")
    uvicorn.run(create(args.phone), host=args.pc, port=18766, proxy_headers=False,
                access_log=False, server_header=False, limit_concurrency=8)
