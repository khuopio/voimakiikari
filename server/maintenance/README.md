While a file named `on` exists in this folder, Caddy answers every API request with
HTTP 503 `{"maintenance":true}`, and the web and Android apps show "the server is being
updated" over their last data. See "Updating the server" in `../README.md`.
