# server

Cache server hosted under voimakiikari.net. It polls Fingrid and ENTSO-E in tiers, keeps 48 h of samples, and serves `/snapshot` and `/history` to the app. It is the only component that holds the API keys, read from `FINGRID_API_KEY` and `ENTSOE_API_KEY`.

Not written yet. See `claude/voimakiikari-spec.md`, sections Architecture and Polling and caching.
