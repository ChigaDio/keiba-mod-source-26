# Tauri で包む(未検証)

この環境には Rust/Tauri がなく、ビルドも実行もしていません。設定ファイルだけの雛形です。

1. `client/dist/config.js` の `api` を、公開する API の入口(トンネルのアドレス)にする。
2. `cargo install tauri-cli` のうえ、`client` で `cargo tauri init` を行い、このフォルダの `tauri.conf.json` に合わせる(`frontendDist` は `../dist`)。
3. サーバー側の `web.allowedOrigins` に Tauri のオリジン(`tauri://localhost` と `http://tauri.localhost`)を加える。
