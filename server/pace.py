"""How long each route's buses take over each 100 m of its road, for the app's estimated live location (the profile in
/live/v1/shape/<route>, API.md). live.py hands it every snapshot it gets from the ministry. Each trip's reports (route,
first departure, bus) are placed on the route's road, the one the app is given, and once the trip has gone unheard for
FORGET, the seconds it spent in each 100 m it was seen all the way across become one record in
HISTORY/pace/<day>/<route>. A route's profile is the median over today and the KEEP_DAYS days before, by the day kind
(Sunday to Thursday, Friday, Saturday) and hour band (from 0, 6, 10, 15 and 19 o'clock) of each trip's first departure,
wherever at least FEWEST trips were seen. A route with less than half its road known sends none, and the app keeps its
old way there. Python's own library only, like live.py.

A new server starts with none. seed() fills the days before today from the Open Bus archive instead (LIVE.md)."""

import array
import base64
import collections
import concurrent.futures
import datetime
import gzip
import http.client
import json
import math
import os
import shutil
import struct
import threading
import time
import urllib.parse
import urllib.request
import zoneinfo

ISRAEL = zoneinfo.ZoneInfo("Asia/Jerusalem")
CELL = 100  # metres
BANDS = (0, 6, 10, 15, 19)  # the hours each band starts at
SLOTS = 3 * len(BANDS)  # day kind by hour band
RECORD = struct.Struct("<BHH")  # a trip: its slot, first cell and number of cells, then a byte a cell
STRIDE = "https://open-bus-stride-api.hasadna.org.il"


def log(*parts):
    print(time.strftime("%Y-%m-%d %H:%M:%S"), *parts, flush=True)


def decode(text):
    """The points of an encoded polyline (live.py's decode)."""
    points, i, lat, lon = [], 0, 0, 0
    while i < len(text):
        steps = []
        for _ in range(2):
            v = shift = 0
            while True:
                b = ord(text[i]) - 63
                i += 1
                v |= (b & 0x1f) << shift
                shift += 5
                if b < 0x20:
                    break
            steps.append(~(v >> 1) if v & 1 else v >> 1)
        lat, lon = lat + steps[0], lon + steps[1]
        points.append((lat / 1e5, lon / 1e5))
    return points


def slot(start):
    """A trip's slot from its first departure: day kind (Sunday to Thursday 0, Friday 1, Saturday 2) by hour band."""
    local = datetime.datetime.fromtimestamp(start, ISRAEL)
    week = local.weekday()
    return (2 if week == 5 else 1 if week == 4 else 0) * len(BANDS) + sum(1 for b in BANDS[1:] if local.hour >= b)


def possible(seconds, metres):
    return seconds > 0 and metres <= 32 * seconds + 30


def quarters(seconds):
    """Seconds as the byte the app reads: quarter seconds, from 1 to 255."""
    return min(255, max(1, int(seconds * 4 + 0.5)))


class Road:
    """A route's road as the app places a bus on it (BusMotion.kt's BusRoad): metres along from its first point, with
    the earth flat around it. A grid of GRID metres holds the parts within REACH of each square, so a place is only
    measured against the parts it can be near."""

    GRID = 250
    REACH = 43  # beyond the 42 m a part can be from a place and still count

    def __init__(self, points):
        lat = self.lat = array.array("d", (p[0] for p in points))
        lon = self.lon = array.array("d", (p[1] for p in points))
        self.east = 111320 * math.cos(math.radians(lat[0]))
        self.dx = array.array("d", ((b - a) * self.east for a, b in zip(lon, lon[1:])))
        self.dy = array.array("d", ((b - a) * 110574 for a, b in zip(lat, lat[1:])))
        self.seg = array.array("d", (math.hypot(x, y) for x, y in zip(self.dx, self.dy)))
        at, total = array.array("d", [0.0]), 0.0
        for s in self.seg:
            total += s
            at.append(total)
        self.at = at
        self.cells = int(at[-1] // CELL) + 1
        grid = {}
        for i, s in enumerate(self.seg):
            if s <= 0:
                continue
            xs = ((lon[i] - lon[0]) * self.east, (lon[i + 1] - lon[0]) * self.east)
            ys = ((lat[i] - lat[0]) * 110574, (lat[i + 1] - lat[0]) * 110574)
            for gx in range(int((min(xs) - self.REACH) // self.GRID), int((max(xs) + self.REACH) // self.GRID) + 1):
                for gy in range(int((min(ys) - self.REACH) // self.GRID), int((max(ys) + self.REACH) // self.GRID) + 1):
                    grid.setdefault((gx, gy), array.array("I")).append(i)
        self.grid = grid

    def locate(self, lat, lon):
        """The nearest place on the road within 32 m; None when the road passes the place twice (another candidate more
        than 75 m along within 10 m of the best)."""
        near = self.grid.get((int((lon - self.lon[0]) * self.east // self.GRID),
                              int((lat - self.lat[0]) * 110574 // self.GRID)))
        if near is None:
            return None
        best, found, other = 32.0, -1.0, math.inf
        for i in near:
            length, dx, dy = self.seg[i], self.dx[i], self.dy[i]
            x, y = (self.lon[i] - lon) * self.east, (self.lat[i] - lat) * 110574
            t = -(x * dx + y * dy) / (length * length)
            t = 0.0 if t < 0.0 else 1.0 if t > 1.0 else t
            gap = math.hypot(x + dx * t, y + dy * t)
            if gap >= 42.0 or abs(x) > length + best + 10 or abs(y) > length + best + 10:
                continue
            m = self.at[i] + length * t
            if found >= 0 and abs(m - found) > 75:
                other = min(other, max(best, gap))
            if gap < best:
                best, found = gap, m
        return found if found >= 0 and other > best + 10 else None

    def seconds(self, reports):
        """Seconds a trip spent in each cell it was seen all the way across: reports are (when, lat, lon, ...) in time
        order. A silence over 150 s starts a new stretch; a place over 30 m behind the last one kept, or further than a bus
        goes in the time, is left out; a stretch counts from 3 places."""
        runs, run = [], []
        for k in range(0, len(reports), 3):
            m = self.locate(reports[k + 1], reports[k + 2])
            if m is None:
                continue
            at = reports[k]
            if run and at - run[-1][0] > 150:
                runs.append(run)
                run = []
            if run and (m < run[-1][1] - 30 or not possible(at - run[-1][0], m - run[-1][1])):
                continue
            run.append((at, max(m, run[-1][1]) if run else m))
        runs.append(run)
        found = {}
        for run in runs:
            if len(run) >= 3:
                self.spread(run, found)
        return found

    def spread(self, run, found):
        """A stretch's time, each step's spread evenly over the road it covered (all in its cell when under 1 m)."""
        last, spent = self.cells - 1, {}
        for (ta, ma), (tb, mb) in zip(run, run[1:]):
            dt = tb - ta
            if mb - ma < 1:
                c = min(int(ma // CELL), last)
                spent[c] = spent.get(c, 0.0) + dt
                continue
            v = (mb - ma) / dt
            for c in range(int(ma // CELL), min(int(mb // CELL), last) + 1):
                lo, hi = max(ma, c * CELL), min(mb, (c + 1) * CELL)
                if hi > lo:
                    spent[c] = spent.get(c, 0.0) + (hi - lo) / v
        for c in range(int(math.ceil(run[0][1] / CELL)), int(run[-1][1] // CELL)):
            found[c] = spent.get(c, 0.0)


class Pace:
    FORGET = 1800  # a trip unheard this long has ended (live.py's Recorder.FORGET)
    AHEAD = 120  # a report stamped this long after now is left out (live.py's AHEAD)
    KEEP_DAYS = 21  # days kept before today
    FEWEST = 3  # trips a cell's time needs
    MOST_REPORTS = 1500  # a trip's reports held; any after are left out
    MOST_TRIPS = 30000  # trips followed at once; a new one past it is not followed
    ROADS_HELD = 100
    PROFILES_HELD = 1000
    PROFILE_FOR = 6 * 3600  # seconds a route's profile is kept before it is worked out again

    def __init__(self, folder, shapes):
        """folder: HISTORY (none kept without it). shapes: a route's encoded road (catalog["shapes"].get)."""
        self.folder = os.path.join(folder, "pace") if folder else ""
        self.shapes = shapes
        self.trips = {}  # (route, first departure, bus): [first departure, its latest report, array (when, lat, lon, ...)]
        self.roads = collections.OrderedDict()  # route: (its encoded road, Road)
        self.profiles = collections.OrderedDict()  # route: (its encoded road, when worked out, profile)
        self.lock = threading.Lock()
        self.pruned = None
        self.failed = None

    def feed(self, doc, clock=None):
        if not self.folder:
            return
        try:
            self._feed(doc, time.time() if clock is None else clock)
            self.failed = None
        except Exception as e:
            if self.failed != repr(e):
                log("pace failing:", repr(e))
                self.failed = repr(e)

    def _feed(self, doc, clock):
        monitored = doc["Siri"]["ServiceDelivery"].get("StopMonitoringDelivery") or []
        if isinstance(monitored, dict):
            monitored = [monitored]
        latest = 0
        for part in monitored:
            for v in part.get("MonitoredStopVisit") or []:
                try:
                    j = v["MonitoredVehicleJourney"]
                    key = (j["LineRef"], j["OriginAimedDepartureTime"], j["VehicleRef"])
                    seen = int(datetime.datetime.fromisoformat(v["RecordedAtTime"]).timestamp())
                    lat, lon = float(j["VehicleLocation"]["Latitude"]), float(j["VehicleLocation"]["Longitude"])
                except (KeyError, ValueError, TypeError):
                    continue
                if seen - clock > self.AHEAD or not lat or not lon:
                    continue
                latest = max(latest, seen)
                self.note(key, seen, lat, lon)
        if latest:
            self.finish(latest)

    def note(self, key, seen, lat, lon):
        trip = self.trips.get(key)
        if trip is None:
            if len(self.trips) >= self.MOST_TRIPS:
                return
            try:
                start = int(datetime.datetime.fromisoformat(key[1]).timestamp())
            except ValueError:
                return
            self.trips[key] = [start, seen, array.array("d", (seen, lat, lon))]
        elif seen > trip[1]:
            trip[1] = seen
            if len(trip[2]) < 3 * self.MOST_REPORTS:
                trip[2].extend((seen, lat, lon))

    def finish(self, latest, everyone=False):
        """Writes each trip unheard for FORGET (every trip, everyone) and drops the days past KEEP_DAYS."""
        for key in [k for k, t in self.trips.items() if everyone or latest - t[1] > self.FORGET]:
            start, _, reports = self.trips.pop(key)
            self.write(key[0], start, reports)
        today = datetime.datetime.fromtimestamp(latest, ISRAEL).date()
        if self.pruned != today and os.path.isdir(self.folder):
            for name in os.listdir(self.folder):
                try:
                    day = datetime.date.fromisoformat(name)
                except ValueError:
                    continue
                if (today - day).days > self.KEEP_DAYS:
                    shutil.rmtree(os.path.join(self.folder, name), ignore_errors=True)
            self.pruned = today

    def road(self, route):
        try:
            path = self.shapes(int(route))
        except (TypeError, ValueError):
            return None
        if not path:
            return None
        with self.lock:
            held = self.roads.get(route)
            if held is not None and held[0] == path:
                self.roads.move_to_end(route)
                return held[1]
        road = Road(decode(path))
        with self.lock:
            self.roads[route] = (path, road)
            while len(self.roads) > self.ROADS_HELD:
                self.roads.popitem(last=False)
        return road

    def write(self, route, start, reports, folder=None):
        road = self.road(str(route))
        if road is None or len(road.at) < 2:
            return
        found = road.seconds(reports)
        if not found:
            return
        first, last = min(found), max(found)
        steps = bytes(quarters(found[c]) if c in found else 0 for c in range(first, last + 1))
        where = os.path.join(folder or self.folder, datetime.datetime.fromtimestamp(start, ISRAEL).date().isoformat())
        os.makedirs(where, exist_ok=True)
        # One write, so a reader never meets half a record but at the very end (profile() leaves that out).
        with open(os.path.join(where, str(route)), "ab") as f:
            f.write(RECORD.pack(slot(start), first, len(steps)) + steps)

    def profile(self, route, path, now=None):
        """{"cell": 100, "steps": base64} for the route whose road is path: a byte a cell, slot by slot (day kind by
        hour band), quarter seconds, 0 unknown. None while too little is known."""
        if not self.folder:
            return None
        now = time.time() if now is None else now
        with self.lock:
            held = self.profiles.get(route)
            if held is not None and held[0] == path and now - held[1] < self.PROFILE_FOR:
                return held[2]
        try:
            found = self.work_out(route, path, now)
        except Exception as e:
            log("pace profile failing:", route, repr(e))
            return None
        with self.lock:
            self.profiles[route] = (path, now, found)
            while len(self.profiles) > self.PROFILES_HELD:
                self.profiles.popitem(last=False)
        return found

    def work_out(self, route, path, now):
        cells = Road(decode(path)).cells
        values = [[[] for _ in range(cells)] for _ in range(SLOTS)]
        today = datetime.datetime.fromtimestamp(now, ISRAEL).date()
        for name in os.listdir(self.folder) if os.path.isdir(self.folder) else ():
            try:
                if not 0 <= (today - datetime.date.fromisoformat(name)).days <= self.KEEP_DAYS:
                    continue
                with open(os.path.join(self.folder, name, str(route)), "rb") as f:
                    data = f.read()
            except (ValueError, OSError):
                continue
            i = 0
            while i + RECORD.size <= len(data):
                kind, first, count = RECORD.unpack_from(data, i)
                i += RECORD.size
                if i + count > len(data) or kind >= SLOTS:
                    break
                row = values[kind]
                for c, b in enumerate(data[i:i + count], first):
                    if b and c < cells:
                        row[c].append(b)
                i += count
        steps, known = bytearray(SLOTS * cells), set()
        for kind, row in enumerate(values):
            for c, v in enumerate(row):
                k = len(v)
                if k < self.FEWEST:
                    continue
                v.sort()
                steps[kind * cells + c] = v[k // 2] if k % 2 else (v[k // 2 - 1] + v[k // 2] + 1) // 2
                known.add(c)
        if 2 * len(known) < cells:
            return None
        return {"cell": CELL, "steps": base64.b64encode(bytes(steps)).decode()}


def stride(path, **query):
    """An Open Bus Stride API list: at most 15,000 rows a request."""
    url = f"{STRIDE}/{path}?" + urllib.parse.urlencode(query)
    error = None
    for attempt in range(6):
        try:
            request = urllib.request.Request(url, headers={"Accept-Encoding": "gzip", "User-Agent": "kav-live"})
            with urllib.request.urlopen(request, timeout=240) as r:
                body = r.read()
                if r.headers.get("Content-Encoding") == "gzip":
                    body = gzip.decompress(body)
            rows = json.loads(body)
            if isinstance(rows, list):
                return rows
            error = ValueError(str(rows)[:200])
        except (OSError, ValueError, http.client.HTTPException) as e:  # a cut answer is an HTTPException
            error = e
        time.sleep(5 * (attempt + 1))
    raise IOError(f"{path}: {error}")


def seed(folder, shapes, days, today=None, workers=6):
    """Fills HISTORY/pace with the days days before today (Israel's) from the Open Bus archive, which keeps the
    ministry's snapshots: each day's trips are asked for by ride, 120 at a time, and written as feed() would have. A day
    already there is left as it is; a day is only put in place once whole."""
    pace = Pace(folder, shapes)
    today = today or datetime.datetime.now(ISRAEL).date()
    for back in range(days, 0, -1):
        day = today - datetime.timedelta(back)
        if os.path.isdir(os.path.join(pace.folder, day.isoformat())):
            log("pace seed:", day, "already there")
            continue
        began = time.time()
        a = datetime.datetime.combine(day, datetime.time(), ISRAEL)
        b = datetime.datetime.combine(day + datetime.timedelta(1), datetime.time(), ISRAEL)
        rides, offset = [], 0  # (ride id, route, first departure)
        while True:
            page = stride("siri_rides/list", limit=15000, offset=offset, order_by="id asc",
                          scheduled_start_time_from=a.isoformat(), scheduled_start_time_to=b.isoformat())
            offset += len(page)
            rides += [(r["id"], r["siri_route__line_ref"], int(datetime.datetime.fromisoformat(r["scheduled_start_time"]).timestamp()))
                      for r in page if r.get("siri_route__line_ref") and shapes(r["siri_route__line_ref"])]
            if len(page) < 15000:
                break
        rides.sort(key=lambda r: (r[1], r[0]))  # a route's trips together, so its road is placed once
        log("pace seed:", day, len(rides), "trips listed", f"in {time.time() - began:.0f} s")
        part = os.path.join(pace.folder, ".seed-" + day.isoformat())
        shutil.rmtree(part, ignore_errors=True)
        batches = [rides[i:i + 120] for i in range(0, len(rides), 120)]

        def reports(batch):
            rows = stride("siri_vehicle_locations/list", limit=15000, siri_rides__ids=",".join(str(r[0]) for r in batch))
            if len(rows) >= 15000 and len(batch) > 1:
                return reports(batch[:len(batch) // 2]) + reports(batch[len(batch) // 2:])
            return rows

        def fetch(batch):
            by = {}
            for x in reports(batch):
                if x.get("lat") and x.get("lon") and x.get("recorded_at_time"):
                    when = int(datetime.datetime.fromisoformat(x["recorded_at_time"]).timestamp())
                    by.setdefault(x["siri_ride__id"], []).append((when, x["lat"], x["lon"]))
            return by

        with concurrent.futures.ThreadPoolExecutor(workers) as pool:
            waiting = collections.deque()  # at most 2 batches a worker asked for ahead
            for n, batch in enumerate(batches + [None] * (2 * workers)):
                if batch is not None:
                    waiting.append((batch, pool.submit(fetch, batch)))
                if len(waiting) < 2 * workers and batch is not None:
                    continue
                if not waiting:
                    break
                done, by = waiting.popleft()
                by = by.result()
                for ride, route, start in done:
                    heard, last = array.array("d"), None
                    for when, lat, lon in sorted(by.get(ride, ())):
                        if when != last:
                            heard.extend((when, lat, lon))
                            last = when
                    pace.write(route, start, heard[:3 * Pace.MOST_REPORTS], part)
                if n % 100 == 0:
                    log("pace seed:", day, f"{n * 120} of {len(rides)} trips")
        os.makedirs(os.path.join(part, day.isoformat()), exist_ok=True)
        os.replace(os.path.join(part, day.isoformat()), os.path.join(pace.folder, day.isoformat()))
        shutil.rmtree(part, ignore_errors=True)
        size = sum(e.stat().st_size for e in os.scandir(os.path.join(pace.folder, day.isoformat())))
        log("pace seed:", day, len(rides), "trips,", f"{size / 1e6:.1f} MB,", f"{time.time() - began:.0f} s")
