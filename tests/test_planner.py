import json
from urllib.parse import parse_qs, urlsplit

import pytest
from planner.google import Planner, Source, configure, event_time
from lan_test import create
from fastapi.testclient import TestClient


class Fake:
    def __init__(self,*responses):
        self.bodies = iter(responses)
        self.calls = []

    def request(self, method, url, **kw):
        self.calls.append((method,url,kw))
        self.body=next(self.bodies)
        self.status_code=200
        return self

    def __enter__(self):
        return self

    def __exit__(self,*args):
        pass

    def iter_content(self,n):
        yield json.dumps(self.body).encode()


def test_oauth_setup(tmp_path):
    path=tmp_path/"test.json"
    path.write_text(json.dumps({"installed":dict(client_id="sample",client_secret="sample",
                                                  auth_uri="https://invalid.example")}))
    flow=configure(path)
    flow.redirect_uri="http://127.0.0.1:12345/"
    url,state=flow.authorization_url(access_type="online")
    assert urlsplit(url).hostname=="accounts.google.com" and state
    params=parse_qs(urlsplit(url).query)
    assert params["code_challenge_method"]==["S256"]


def test_lists_and_completion():
    http=Fake({"items":[{"id":"a","title":"A"}],"nextPageToken":"next"},
              {"items":[{"id":"b","title":"B"}]},
              {"items":[{"id":"c","summary":"Termine"}]},
              {"items":[dict(id="t/1",title="Brot",status="needsAction",etag="rev",due="2026-03-29T00:00:00Z"),
                        dict(id="old",status="completed")]},
              {"id":"t/1","status":"completed"})
    api=Planner(http)
    cal,a,b=api.sources()
    assert [cal.name,a.name,b.name]==["Termine","A","B"]
    assert http.calls[1][2]["params"]["pageToken"]=="next"
    task,=api.load(b)
    assert task.when=="29.03.2026"
    with pytest.raises(ValueError):
        api.complete(a,task)
    api.complete(b,task)
    method,url,kw=http.calls[-1]
    assert method=="PATCH" and url.endswith("/lists/b/tasks/t%2F1")
    assert kw["json"]=={"status":"completed"} and kw["headers"]=={"If-Match":"rev"}
    with pytest.raises(ValueError):
        api.complete(b,task)


def test_agenda():
    assert event_time({"start":{"date":"2026-05-01"},"end":{"date":"2026-05-03"}})=="01.05. – 02.05. ganztägig"
    http=Fake({"items":[dict(summary="Meeting",start={"dateTime":"2026-06-02T10:00:00Z"},
                             end={"dateTime":"2026-06-02T11:00:00Z"}),dict(status="cancelled")]})
    entry,=Planner(http).load(Source("Kalender","test@example.org","Arbeit"))
    assert entry.when=="02.06. 12:00–13:00"
    assert http.calls[0][2]["params"]["singleEvents"]=="true"


def test_no_personal_routes():
    client=TestClient(create("192.168.1.23"),client=("192.168.1.23",80))
    for route in ("/v1/calendar","/v1/tasks","/google"):
        assert client.get(route).status_code==404
