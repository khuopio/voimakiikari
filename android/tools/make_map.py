#!/usr/bin/env python3
"""Builds app/src/main/assets/map_base.txt, the outline map behind the Transfers screen.

Source: Natural Earth 1:10m admin-0 countries and lakes (public domain),
https://github.com/nvkelso/natural-earth-vector/tree/master/geojson

Usage: python3 make_map.py ne_10m_admin_0_countries.geojson ne_10m_lakes.geojson > ../app/src/main/assets/map_base.txt

Output format, one shape per line:  <name> <x,y> <x,y> ...
Coordinates are longitude and latitude in hundredths of a degree (integers), clipped to
the map's bounding box. The app projects them; keep the box in sync with MapProjection.kt.
"""
import json
import sys

from shapely.geometry import box, shape
from shapely.ops import unary_union

LON_MIN, LON_MAX, LAT_MIN, LAT_MAX = 14.0, 33.0, 58.3, 70.4
TOLERANCE = 0.025  # degrees
COUNTRIES = {"FIN": "FI", "ALD": "AX", "SWE": "SE", "NOR": "NO", "EST": "EE", "RUS": "RU", "LVA": "LV"}
MIN_LAKE_AREA = 0.06  # square degrees: Saimaa, Päijänne, Inari, Oulujärvi and similar

clip = box(LON_MIN, LAT_MIN, LON_MAX, LAT_MAX)


def rings(geom):
    polys = [geom] if geom.geom_type == "Polygon" else list(getattr(geom, "geoms", []))
    for p in polys:
        if p.geom_type != "Polygon" or p.is_empty:
            continue
        yield p.exterior.coords


def emit(name, geom):
    geom = geom.intersection(clip).simplify(TOLERANCE, preserve_topology=True)
    for coords in rings(geom):
        pts = [f"{round(x * 100)},{round(y * 100)}" for x, y in coords]
        if len(pts) >= 4:
            print(name, " ".join(pts))


countries = json.load(open(sys.argv[1]))
by_code = {}
for f in countries["features"]:
    code = f["properties"].get("ADM0_A3")
    if code in COUNTRIES:
        by_code.setdefault(COUNTRIES[code], []).append(shape(f["geometry"]))
for name in ["SE", "NO", "RU", "LV", "EE", "FI", "AX"]:
    if name in by_code:
        emit(name, unary_union(by_code[name]))

lakes = json.load(open(sys.argv[2]))
for f in lakes["features"]:
    g = shape(f["geometry"])
    if g.intersects(clip) and g.intersection(clip).area >= MIN_LAKE_AREA:
        emit("LAKE", g)
