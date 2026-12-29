"""Single-user Google adapter. No token files, network listeners or background sync."""
import json
from dataclasses import dataclass
from datetime import datetime, time, timedelta
from pathlib import Path
from urllib.parse import quote
from zoneinfo import ZoneInfo

from google.auth.transport.requests import AuthorizedSession
from google_auth_oauthlib.flow import InstalledAppFlow

BERLIN = ZoneInfo("Europe/Berlin")
CAL = "https://www.googleapis.com/calendar/v3"
TASK = "https://tasks.googleapis.com/tasks/v1"
SCOPES = ["https://www.googleapis.com/auth/" + suffix for suffix in (
    "calendar.calendarlist.readonly", "calendar.events.readonly", "tasks")]


PEOPLE = "https://people.googleapis.com/v1/people/me/connections"
CONTACTS = "https://www.googleapis.com/auth/contacts.readonly"
PHOTOS = "https://www.googleapis.com/auth/photoslibrary.appendonly"
OWN_PHOTOS = "https://www.googleapis.com/auth/photoslibrary.readonly.appcreateddata"


@dataclass(frozen=True)
class Source:
    kind: str
    id: str
    name: str
    primary: bool = False
    color: str = "#4285f4"
    selected: bool = True


@dataclass(frozen=True)
class Entry:
    title: str
    when: str
    task_id: str = ""
    etag: str = ""


def configure(path):
    if Path(path).stat().st_size > 32768:
        raise ValueError()
    client = json.loads(Path(path).read_bytes())["installed"]
    # Allow no caller-provided endpoints or redirect targets.
    config = {"installed": {
        "client_id": client["client_id"], "client_secret": client["client_secret"],
        "auth_uri": "https://accounts.google.com/o/oauth2/auth",
        "token_uri": "https://oauth2.googleapis.com/token"}}
    return InstalledAppFlow.from_client_config(config, SCOPES, autogenerate_code_verifier=True)


def login(path):
    flow = configure(path)
    creds = flow.run_local_server(
        host="127.0.0.1", port=0, timeout_seconds=180, authorization_prompt_message=None,
        access_type="online", success_message="Zurueck zu RetroHub. Dieses Fenster kann geschlossen werden.")
    if creds.granted_scopes is not None and not set(SCOPES).issubset(creds.granted_scopes):
        raise PermissionError()
    return Planner(AuthorizedSession(creds, max_refresh_attempts=0))


def segment(value):
    if not value or value in (".", ".."):
        raise ValueError()
    return quote(value, safe="")


def event_time(event):
    start, end = event["start"], event["end"]
    if "date" in start:
        first = datetime.fromisoformat(start["date"])
        last = datetime.fromisoformat(end["date"]) - timedelta(days=1)
        return first.strftime("%d.%m.") + (last.strftime(" – %d.%m.") if last > first else "") + " ganztägig"
    a, b = [datetime.fromisoformat(t["dateTime"]).astimezone(BERLIN) for t in (start, end)]
    return a.strftime("%d.%m. %H:%M") + b.strftime("–%H:%M" if a.date()==b.date() else " – %d.%m. %H:%M")


class Planner:
    def __init__(self, session):
        self.session = session
        self.visible = set()

    def request(self, url, method="GET", **kwargs):
        with self.session.request(method, url, timeout=(5, 12), stream=True,
                                  allow_redirects=False, **kwargs) as result:
            if result.status_code != 200:
                raise RuntimeError(result.status_code)
            data = bytearray()
            for chunk in result.iter_content(16384):
                data.extend(chunk)
                if len(data) > 512*1024:
                    raise ValueError()
            return json.loads(data)

    def pages(self, url, **params):
        for _ in range(25):
            page = self.request(url, params=dict(params, maxResults=100))
            yield from page.get("items", [])
            token = page.get("nextPageToken")
            if not token:
                return
            params["pageToken"] = token
        raise OverflowError()

    def sources(self, kind=None):
        lists = [Source("Tasks", x["id"], x.get("title") or "Ohne Titel")
                 for x in self.pages(TASK+"/users/@me/lists", fields="nextPageToken,items(id,title)")] if kind != "Kalender" else []
        calendars = [Source("Kalender", x["id"], x.get("summaryOverride") or x.get("summary") or "Kalender", bool(x.get("primary")),
                            x.get("backgroundColor") or "#4285f4", x.get("selected",True))
                     for x in self.pages(CAL+"/users/me/calendarList",
                         fields="nextPageToken,items(id,summary,summaryOverride,accessRole,primary,backgroundColor,selected)")
                     if x.get("accessRole") not in ("freeBusyReader", "none")] if kind != "Tasks" else []
        return calendars + lists

    def contacts(self):
        fields = {"names": "displayName,givenName,middleName,familyName", "phoneNumbers": "value,type",
                  "emailAddresses": "value,type", "organizations": "name,title",
                  "addresses": "formattedValue,type,streetAddress,postalCode,city,country", "birthdays": "date"}
        params = dict(pageSize=200, personFields=",".join(fields), sources="READ_SOURCE_TYPE_CONTACT",
                      fields="nextPageToken,connections("+",".join(f"{k}({v})" for k, v in fields.items())+")")
        rows = []
        for _ in range(50):
            page = self.request(PEOPLE, params=params)
            rows += page.get("connections", [])
            if not page.get("nextPageToken"):
                return rows
            params["pageToken"] = page["nextPageToken"]
        raise OverflowError()

    def month(self, sources, first, stop):
        days = [[] for _ in range((stop-first).days)]
        for source in sources:
            if not source.selected:
                continue
            events = self.pages(CAL+"/calendars/"+segment(source.id)+"/events",
                timeMin=first.isoformat(), timeMax=stop.isoformat(), singleEvents="true",
                orderBy="startTime", timeZone="Europe/Berlin",
                fields="nextPageToken,items(summary,start,end,status)")
            for event in events:
                if event.get("status")=="cancelled":
                    continue
                whole = "date" in event["start"]
                if whole:
                    a,b = [datetime.fromisoformat(event[k]["date"]).replace(tzinfo=BERLIN)
                           for k in ("start","end")]
                else:
                    a,b = [datetime.fromisoformat(event[k]["dateTime"]).astimezone(BERLIN)
                           for k in ("start","end")]
                day = max(first,a.replace(hour=0,minute=0,second=0,microsecond=0))
                title = event.get("summary") or "Belegt"
                entry = Entry(title,event_time(event)+" · "+source.name)
                while day < min(stop,b):
                    stamp = "Ganztägig" if whole else "ab Vortag" if a<day else a.strftime("%H:%M")
                    days[(day-first).days].append((not whole,a,source,stamp,entry))
                    day += timedelta(days=1)
        for day in days:
            day.sort(key=lambda row: row[:2])
        return days

    def load(self, source, week=0):
        self.visible.clear()
        if source.kind == "Kalender":
            day = datetime.now(BERLIN).date() + timedelta(days=week*7)
            start = datetime.combine(day, time.min, BERLIN)
            rows = self.pages(CAL+"/calendars/"+segment(source.id)+"/events",
                timeMin=start.isoformat(), timeMax=(start+timedelta(days=7)).isoformat(),
                singleEvents="true", orderBy="startTime", timeZone="Europe/Berlin",
                fields="nextPageToken,items(summary,start,end,status)")
            return [Entry(x.get("summary") or "Belegt", event_time(x))
                    for x in rows if x.get("status") != "cancelled"]
        rows = self.pages(TASK+"/lists/"+segment(source.id)+"/tasks",
            showCompleted="false", showDeleted="false", showHidden="false",
            showAssigned="true", fields="nextPageToken,items(id,title,due,status,etag)")
        entries = [Entry(x.get("title") or "Ohne Titel",
                         datetime.fromisoformat(x["due"][:10]).strftime("%d.%m.%Y") if x.get("due") else "Ohne Datum",
                         x["id"], x.get("etag", "")) for x in rows if x.get("status")=="needsAction"]
        self.visible = {(source, item) for item in entries}
        return entries

    def complete(self, source, item):
        if source.kind != "Tasks" or (source, item) not in self.visible or not item.etag:
            raise ValueError()
        self.visible.remove((source, item))
        self.request(TASK+"/lists/"+segment(source.id)+"/tasks/"+segment(item.task_id),
                     "PATCH", headers={"If-Match":item.etag}, json={"status":"completed"},
                     params={"fields":"id,status"})
