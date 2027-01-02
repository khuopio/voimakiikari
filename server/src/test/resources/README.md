# Test fixtures

These files are hand-written in the shape of the real responses; the values are made up.
Cloud sessions cannot reach data.fingrid.fi, so no response was recorded from the live API yet.
When you have a key, replace them with recordings, for example:

    curl -H "x-api-key: $FINGRID_API_KEY" \
      "https://data.fingrid.fi/api/datasets/87/data?startTime=2026-12-05T10:00:00Z&endTime=2026-12-05T10:10:00Z&format=json&pageSize=2&page=1&sortBy=startTime&sortOrder=asc"

- `fingrid-87-page1.json`, `fingrid-87-page2.json`: dataset 87 split over two pages.
- `entsoe-a44-a03.xml`: an ENTSO-E day-ahead price document using curve type A03, where repeated prices are left out.
- `entsoe-ack.xml`: ENTSO-E's answer when no data is available yet.
- `frequency-events.json`: real Fingrid data (CC BY 4.0) around midnight CET on 30 and 31 December 2026, as `/history` served it: the frequency deviations of those nights.
- `entsoe-a09-schedule.xml`: a scheduled exchange document, 1,400 MW falling to 600 MW at 23:00 UTC; made up.
