#!/usr/bin/env bash
# =============================================================================
#  競馬MOD サーバー管理スクリプト(AlmaLinux 8/9・Docker)
#
#    sudo ./keiba-server.sh install     Docker・NeoForge サーバー・監視をまとめて用意して起動
#         keiba-server start | stop | restart | status | logs | console | web
#         keiba-server recreate         設定(server.env)を変えたあと、コンテナを作り直す(ワールドは消えません)
#         keiba-server backup           ワールドとMODのデータを tar.gz に保存
#         keiba-server update-mod <jar> MODのjarを入れ替えて再起動
#         keiba-server watchdog-install | watchdog-remove | watchdog-status
#
#  設定は /opt/keiba/server.env(はじめに自動で作られます。マイクラ・NeoForge のバージョンもここ)。
#  イメージは itzg/minecraft-server(NeoForge 対応・Java 25 版)を使います。
# =============================================================================
set -euo pipefail

BASE_DIR="${KEIBA_HOME:-/opt/keiba}"
ENV_FILE="$BASE_DIR/server.env"
DATA_DIR="$BASE_DIR/data"
STATE_DIR="$BASE_DIR/state"
BACKUP_DIR_DEFAULT="$BASE_DIR/backups"
STOP_FLAG="$STATE_DIR/stopped"
SCRIPT_PATH="$(readlink -f "${BASH_SOURCE[0]}")"
BIN_LINK="/usr/local/bin/keiba-server"

say()  { printf '%s\n' "$*"; }
info() { printf '\033[32m[keiba]\033[0m %s\n' "$*"; }
warn() { printf '\033[33m[keiba] 注意:\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[31m[keiba] エラー:\033[0m %s\n' "$*" >&2; exit 1; }

need_root() { [ "$(id -u)" -eq 0 ] || die "root で実行してください(sudo $0 $*)"; }

# ---------------------------------------------------------------- 設定
write_default_env() {
  mkdir -p "$BASE_DIR"
  cat > "$ENV_FILE" <<'ENVEOF'
# 競馬MOD サーバーの設定(このファイルを書きかえたら、`keiba-server recreate` で反映)

# --- バージョン(ここで指定します) -------------------------------------------
MC_VERSION="26.4"                  # Minecraft のバージョン
NEOFORGE_VERSION="26.4.0.16-beta"  # NeoForge のバージョン(latest / beta も可)
JAVA_TAG="java25"                  # Docker イメージの Java 版(Minecraft 26.x は java25。1.21.1 なら java21)
IMAGE="itzg/minecraft-server"

# --- サーバー -------------------------------------------------------------
CONTAINER_NAME="keiba-mc"
MEMORY="6G"                        # Java に割り当てるメモリ(サーバーのメモリより小さく)
MC_PORT="25565"                    # マイクラの接続ポート(TCP)
ONLINE_MODE="TRUE"                 # 正規アカウントだけ入れる
OPS=""                             # OP(管理人)のユーザー名。カンマ区切り 例: "Alice,Bob"
MAX_PLAYERS="20"
VIEW_DISTANCE="10"
SIMULATION_DISTANCE="8"
MOTD="競馬サーバー"
TZ="Asia/Tokyo"
STOP_TIMEOUT="180"                 # 止めるときに、セーブを待つ秒数
EXTRA_ENV=""                       # 追加の環境変数(空白区切り) 例: "DIFFICULTY=peaceful SPAWN_PROTECTION=0"

# --- 管理Web(競馬MODの管理画面) -------------------------------------------
WEB_PORT="8765"
WEB_PUBLISH="127.0.0.1"            # 127.0.0.1=このサーバーの中からだけ(おすすめ。SSHのポート転送で見る)。外へ出すなら 0.0.0.0(HTTPSではないので注意)

# --- 監視(落ちていたら自動で再起動) ---------------------------------------
WATCHDOG_INTERVAL_SEC="60"         # 見る間隔(秒)
WATCHDOG_FAILS="3"                 # 「応答なし(unhealthy)」がこの回数続いたら再起動
WATCHDOG_MAX_RESTARTS="5"          # この時間のあいだに、これ以上は自動で再起動しない(再起動の無限ループ防止)
WATCHDOG_WINDOW_MIN="30"
WEBHOOK_URL=""                     # 落ちた・再起動したときの通知先(Discord の Webhook URL など。空なら通知しない)

# --- バックアップ -----------------------------------------------------------
BACKUP_DIR=""                      # 空なら /opt/keiba/backups
BACKUP_KEEP="7"                    # 残す世代数
ENVEOF
}

load_env() {
  [ -f "$ENV_FILE" ] || write_default_env
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  : "${CONTAINER_NAME:=keiba-mc}" "${IMAGE:=itzg/minecraft-server}" "${JAVA_TAG:=java25}" "${MEMORY:=6G}" "${MC_PORT:=25565}" "${WEB_PORT:=8765}"
  : "${WEB_PUBLISH:=127.0.0.1}" "${STOP_TIMEOUT:=180}" "${WATCHDOG_INTERVAL_SEC:=60}" "${WATCHDOG_FAILS:=3}" "${WATCHDOG_MAX_RESTARTS:=5}" "${WATCHDOG_WINDOW_MIN:=30}"
  : "${BACKUP_DIR:=$BACKUP_DIR_DEFAULT}" "${BACKUP_KEEP:=7}" "${TZ:=Asia/Tokyo}" "${ONLINE_MODE:=TRUE}" "${MAX_PLAYERS:=20}" "${VIEW_DISTANCE:=10}" "${SIMULATION_DISTANCE:=8}"
  : "${MOTD:=競馬サーバー}" "${OPS:=}" "${EXTRA_ENV:=}" "${WEBHOOK_URL:=}" "${MC_VERSION:=26.4}" "${NEOFORGE_VERSION:=26.4.0.16-beta}"
  mkdir -p "$STATE_DIR" "$DATA_DIR/mods" "$DATA_DIR/config"
}

notify() {   # Webhook に通知(失敗しても止めない)
  [ -n "${WEBHOOK_URL:-}" ] || return 0
  local msg="[$(hostname)] $1"
  msg="${msg//\\/\\\\}"; msg="${msg//\"/\\\"}"
  curl -fsS -m 10 -H 'Content-Type: application/json' -d "{\"content\":\"${msg}\"}" "$WEBHOOK_URL" >/dev/null 2>&1 || true
}

log_wd() { printf '%s %s\n' "$(date '+%F %T')" "$*" >> "$STATE_DIR/watchdog.log"; }

# ---------------------------------------------------------------- Docker
docker_ok() { command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; }

ensure_docker_running() {
  command -v docker >/dev/null 2>&1 || die "docker が入っていません。先に sudo $0 install を実行してください"
  if ! docker info >/dev/null 2>&1; then
    command -v systemctl >/dev/null 2>&1 && systemctl start docker 2>/dev/null || true
    sleep 2
    docker info >/dev/null 2>&1 || die "docker が動いていません(systemctl status docker を見てください)"
  fi
}

install_docker() {
  if command -v docker >/dev/null 2>&1; then info "Docker は入っています: $(docker --version)"; return; fi
  . /etc/os-release
  case "${ID:-}" in
    almalinux|rocky|rhel|centos|ol) ;;
    *) warn "AlmaLinux 以外(${ID:-?})です。Docker の公式の手順に近い方法で入れます" ;;
  esac
  info "Docker をインストールします(公式リポジトリ)"
  dnf -y install dnf-plugins-core curl tar >/dev/null
  # podman-docker は docker と衝突するので外す(あれば)
  rpm -q podman-docker >/dev/null 2>&1 && dnf -y remove podman-docker || true
  dnf config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
  dnf -y install docker-ce docker-ce-cli containerd.io docker-compose-plugin
  systemctl enable --now docker
  info "Docker を入れました: $(docker --version)"
}

setup_firewall() {
  if command -v firewall-cmd >/dev/null 2>&1 && systemctl is-active --quiet firewalld 2>/dev/null; then
    firewall-cmd --permanent --add-port="${MC_PORT}/tcp" >/dev/null && firewall-cmd --reload >/dev/null
    info "ファイアウォール: ${MC_PORT}/tcp を開けました(管理Webのポート ${WEB_PORT} は開けていません)"
  else
    warn "firewalld が動いていません。クラウドのセキュリティグループ等で ${MC_PORT}/tcp を開けてください"
  fi
}

rcon_password() {
  local f="$STATE_DIR/rcon.pass"
  if [ ! -s "$f" ]; then ( umask 077; head -c 24 /dev/urandom | base64 | tr -d '/+=\n' > "$f" ); fi
  cat "$f"
}

prepare_mod_config() {
  # 競馬MODの管理Webを、コンテナの外(このサーバー)から見られるようにする(コンテナの中では 0.0.0.0 で待つ。外への公開は WEB_PUBLISH で決める)
  local cfg="$DATA_DIR/config/keiba-common.toml"
  mkdir -p "$DATA_DIR/config"
  if [ ! -f "$cfg" ]; then
    printf '[web]\n\tport = %s\n\tbindAddress = "0.0.0.0"\n' "$WEB_PORT" > "$cfg"
  else
    sed -i -E "s/^([[:space:]]*bindAddress[[:space:]]*=[[:space:]]*).*/\1\"0.0.0.0\"/; s/^([[:space:]]*port[[:space:]]*=[[:space:]]*)[0-9]+/\1${WEB_PORT}/" "$cfg"
  fi
  chown -R 1000:1000 "$DATA_DIR" 2>/dev/null || true
}

container_state() { docker inspect -f '{{.State.Status}}' "$CONTAINER_NAME" 2>/dev/null || echo missing; }

create_container() {
  prepare_mod_config
  local pw; pw="$(rcon_password)"
  local extra=()
  # shellcheck disable=SC2206
  [ -n "$EXTRA_ENV" ] && for kv in $EXTRA_ENV; do extra+=(-e "$kv"); done
  info "コンテナを作ります: ${IMAGE}:${JAVA_TAG}  Minecraft ${MC_VERSION} / NeoForge ${NEOFORGE_VERSION}"
  docker pull "${IMAGE}:${JAVA_TAG}" >/dev/null
  docker run -d --name "$CONTAINER_NAME" --restart unless-stopped --stop-timeout "$STOP_TIMEOUT" \
    -p "${MC_PORT}:25565" -p "${WEB_PUBLISH}:${WEB_PORT}:${WEB_PORT}" \
    -v "$DATA_DIR:/data:Z" \
    -e EULA=TRUE -e TYPE=NEOFORGE -e VERSION="$MC_VERSION" -e NEOFORGE_VERSION="$NEOFORGE_VERSION" \
    -e MEMORY="$MEMORY" -e USE_AIKAR_FLAGS=true -e TZ="$TZ" -e ONLINE_MODE="$ONLINE_MODE" -e OPS="$OPS" \
    -e MAX_PLAYERS="$MAX_PLAYERS" -e VIEW_DISTANCE="$VIEW_DISTANCE" -e SIMULATION_DISTANCE="$SIMULATION_DISTANCE" -e MOTD="$MOTD" \
    -e ENABLE_RCON=true -e RCON_PASSWORD="$pw" -e UID=1000 -e GID=1000 \
    "${extra[@]}" "${IMAGE}:${JAVA_TAG}" >/dev/null
}

# ---------------------------------------------------------------- 操作
cmd_start() {
  load_env; ensure_docker_running
  rm -f "$STOP_FLAG"
  case "$(container_state)" in
    missing) create_container ;;
    running) info "すでに動いています"; return 0 ;;
    paused)  docker unpause "$CONTAINER_NAME" >/dev/null ;;
    *)       docker start "$CONTAINER_NAME" >/dev/null ;;
  esac
  info "起動しました。起動の進み具合: keiba-server logs(「Done」が出たら遊べます。初回は NeoForge の準備で数分かかります)"
}

cmd_stop() {
  load_env; ensure_docker_running
  mkdir -p "$STATE_DIR"; : > "$STOP_FLAG"   # 監視が勝手に再起動しないように
  case "$(container_state)" in
    running|paused|restarting)
      info "止めています(セーブを待つので、少しかかります)"
      docker stop -t "$STOP_TIMEOUT" "$CONTAINER_NAME" >/dev/null ;;
    *) info "もう止まっています" ;;
  esac
  info "止めました(監視も再起動しません。再開は keiba-server start)"
}

cmd_restart() {
  load_env; ensure_docker_running
  rm -f "$STOP_FLAG"
  case "$(container_state)" in
    missing) create_container ;;
    *) info "再起動します"; docker restart -t "$STOP_TIMEOUT" "$CONTAINER_NAME" >/dev/null ;;
  esac
  info "再起動しました"
}

cmd_recreate() {
  load_env; ensure_docker_running
  info "コンテナを作り直します(ワールドと設定は $DATA_DIR に残ります)"
  docker rm -f "$CONTAINER_NAME" >/dev/null 2>&1 || true
  rm -f "$STOP_FLAG"
  create_container
  info "作り直しました"
}

cmd_status() {
  load_env
  command -v docker >/dev/null 2>&1 || die "docker が入っていません"
  local st; st="$(container_state)"
  say "コンテナ: $CONTAINER_NAME  状態: $st"
  if [ -f "$STOP_FLAG" ]; then say "監視: 手動で止めているため、自動再起動しません(keiba-server start で解除)"; fi
  if [ "$st" = "running" ]; then
    say "ヘルス: $(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}なし{{end}}' "$CONTAINER_NAME")"
    say "起動から: $(docker inspect -f '{{.State.StartedAt}}' "$CONTAINER_NAME")"
    say "メモリ/CPU: $(docker stats --no-stream --format '{{.MemUsage}} / {{.CPUPerc}}' "$CONTAINER_NAME" 2>/dev/null || echo ?)"
    say "接続中: $(docker exec "$CONTAINER_NAME" rcon-cli list 2>/dev/null || echo '(まだ応答なし)')"
  fi
  if command -v systemctl >/dev/null 2>&1; then
    say "監視タイマー: $(systemctl is-active keiba-watchdog.timer 2>/dev/null || echo 未導入)"
  fi
  [ -f "$STATE_DIR/watchdog.log" ] && { say "--- 監視のログ(最新5行) ---"; tail -n 5 "$STATE_DIR/watchdog.log"; }
  return 0
}

cmd_logs() { load_env; ensure_docker_running; docker logs --tail "${2:-200}" -f "$CONTAINER_NAME"; }

cmd_console() {
  load_env; ensure_docker_running
  info "サーバーのコンソールにつなぎます(抜けるには exit か Ctrl+C)。例: op 名前 / list / keiba web token"
  docker exec -it "$CONTAINER_NAME" rcon-cli
}

cmd_web() {
  load_env
  local cfg="$DATA_DIR/config/keiba-common.toml" tok=""
  [ -f "$cfg" ] && tok="$(sed -nE 's/^[[:space:]]*token[[:space:]]*=[[:space:]]*"([^"]*)".*/\1/p' "$cfg" | head -n1)"
  say "管理Web: http://127.0.0.1:${WEB_PORT}/?token=${tok:-(初回の起動後に作られます)}"
  if [ "$WEB_PUBLISH" = "127.0.0.1" ]; then
    say "このサーバーの外からは、SSHのポート転送で見ます(自分のPCで実行):"
    say "  ssh -L ${WEB_PORT}:127.0.0.1:${WEB_PORT} <ユーザー>@<このサーバーのIP>   → ブラウザで http://127.0.0.1:${WEB_PORT}/?token=..."
  fi
}

cmd_backup() {
  load_env; ensure_docker_running
  mkdir -p "$BACKUP_DIR"
  local out="$BACKUP_DIR/keiba-$(date +%Y%m%d-%H%M%S).tar.gz"
  if [ "$(container_state)" = "running" ]; then
    docker exec "$CONTAINER_NAME" rcon-cli save-off >/dev/null 2>&1 || true
    docker exec "$CONTAINER_NAME" rcon-cli save-all flush >/dev/null 2>&1 || true
    sleep 3
  fi
  tar -C "$BASE_DIR" -czf "$out" --exclude='data/logs' --exclude='data/crash-reports' data
  if [ "$(container_state)" = "running" ]; then docker exec "$CONTAINER_NAME" rcon-cli save-on >/dev/null 2>&1 || true; fi
  info "バックアップしました: $out ($(du -h "$out" | cut -f1))"
  # 古いものを消す
  # shellcheck disable=SC2012
  ls -1t "$BACKUP_DIR"/keiba-*.tar.gz 2>/dev/null | tail -n +"$((BACKUP_KEEP + 1))" | xargs -r rm -f
}

cmd_update_mod() {
  load_env
  local jar="${2:-}"
  [ -n "$jar" ] && [ -f "$jar" ] || die "使いかた: keiba-server update-mod /path/to/keiba-mod.jar"
  mkdir -p "$DATA_DIR/mods"
  cp -f "$jar" "$DATA_DIR/mods/$(basename "$jar")"
  chown 1000:1000 "$DATA_DIR/mods/$(basename "$jar")" 2>/dev/null || true
  info "MODを入れました: $DATA_DIR/mods/$(basename "$jar")  (同じMODの古いjarが mods にあれば、消してください)"
  ls -1 "$DATA_DIR/mods"
  cmd_restart
}

# ---------------------------------------------------------------- 監視
# 1回ぶんの見まわり(systemd のタイマーが毎分呼ぶ)。手動で止めているときは何もしない。
cmd_watchdog_run() {
  load_env
  [ -f "$STOP_FLAG" ] && exit 0
  command -v docker >/dev/null 2>&1 || exit 0
  if ! docker info >/dev/null 2>&1; then
    log_wd "docker が止まっています。起動を試みます"
    command -v systemctl >/dev/null 2>&1 && systemctl start docker 2>/dev/null || true
    sleep 3
    docker info >/dev/null 2>&1 || { notify "Docker が動いていません"; exit 0; }
  fi
  local st fails_file="$STATE_DIR/unhealthy.count" hist="$STATE_DIR/restarts.log"
  st="$(container_state)"
  restart_allowed() {   # 一定時間のうちに何度も再起動していたら、止める(ループ防止)
    local now since n
    now="$(date +%s)"; since=$((now - WATCHDOG_WINDOW_MIN * 60))
    touch "$hist"
    awk -v s="$since" '$1 >= s' "$hist" > "$hist.tmp" && mv "$hist.tmp" "$hist"
    n="$(wc -l < "$hist")"
    if [ "$n" -ge "$WATCHDOG_MAX_RESTARTS" ]; then
      log_wd "再起動が ${WATCHDOG_WINDOW_MIN} 分に ${n} 回。ループの疑いがあるので、自動の再起動を見送ります"
      [ -f "$STATE_DIR/loop.notified" ] || { notify "再起動が続いています(${WATCHDOG_WINDOW_MIN}分に${n}回)。自動の再起動を止めました。ログを確認してください"; : > "$STATE_DIR/loop.notified"; }
      return 1
    fi
    rm -f "$STATE_DIR/loop.notified"
    date +%s >> "$hist"
    return 0
  }
  case "$st" in
    running)
      local health
      health="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$CONTAINER_NAME")"
      if [ "$health" = "unhealthy" ]; then
        local c=0; [ -f "$fails_file" ] && c="$(cat "$fails_file")"; c=$((c + 1)); echo "$c" > "$fails_file"
        log_wd "応答なし(unhealthy) $c/${WATCHDOG_FAILS}"
        if [ "$c" -ge "$WATCHDOG_FAILS" ]; then
          if restart_allowed; then
            log_wd "再起動します(応答なしが続いた)"; notify "マイクラが応答しないので再起動します"
            docker restart -t 60 "$CONTAINER_NAME" >/dev/null 2>&1 || log_wd "再起動に失敗"
            rm -f "$fails_file"
          fi
        fi
      else
        rm -f "$fails_file" "$STATE_DIR/loop.notified"
      fi ;;
    paused) log_wd "一時停止していたので再開します"; docker unpause "$CONTAINER_NAME" >/dev/null 2>&1 || true ;;
    missing)
      if restart_allowed; then log_wd "コンテナがありません。作り直します"; notify "マイクラのコンテナが無かったので作り直しました"; create_container || log_wd "作り直しに失敗"; fi ;;
    *)  # exited / dead / created / restarting など = 落ちている
      if [ "$st" = "restarting" ]; then exit 0; fi
      local code; code="$(docker inspect -f '{{.State.ExitCode}}' "$CONTAINER_NAME" 2>/dev/null || echo '?')"
      if restart_allowed; then
        log_wd "落ちていました(状態 $st・終了コード $code)。起動します"
        notify "マイクラが落ちていました(終了コード $code)。自動で再起動します"
        docker start "$CONTAINER_NAME" >/dev/null 2>&1 || log_wd "起動に失敗"
      fi ;;
  esac
}

cmd_watchdog_install() {
  need_root "$@"; load_env
  command -v systemctl >/dev/null 2>&1 || die "systemd がありません"
  ln -sf "$SCRIPT_PATH" "$BIN_LINK"
  cat > /etc/systemd/system/keiba-watchdog.service <<UNIT
[Unit]
Description=Keiba Minecraft watchdog (1回ぶんの見まわり)
After=docker.service
Wants=docker.service

[Service]
Type=oneshot
Environment=KEIBA_HOME=$BASE_DIR
ExecStart=$BIN_LINK watchdog-run
UNIT
  cat > /etc/systemd/system/keiba-watchdog.timer <<UNIT
[Unit]
Description=Keiba Minecraft watchdog timer

[Timer]
OnBootSec=2min
OnUnitActiveSec=${WATCHDOG_INTERVAL_SEC}s
AccuracySec=5s
Unit=keiba-watchdog.service

[Install]
WantedBy=timers.target
UNIT
  systemctl daemon-reload
  systemctl enable --now keiba-watchdog.timer
  info "監視を入れました(${WATCHDOG_INTERVAL_SEC}秒ごと)。落ちていたら自動で再起動します。手動で止めたいときは keiba-server stop(監視は再起動しません)"
}

cmd_watchdog_remove() {
  need_root "$@"
  systemctl disable --now keiba-watchdog.timer 2>/dev/null || true
  rm -f /etc/systemd/system/keiba-watchdog.service /etc/systemd/system/keiba-watchdog.timer
  systemctl daemon-reload
  info "監視を外しました"
}

cmd_watchdog_status() {
  load_env
  systemctl status keiba-watchdog.timer --no-pager 2>/dev/null || say "監視タイマーは入っていません(keiba-server watchdog-install)"
  [ -f "$STATE_DIR/watchdog.log" ] && tail -n 20 "$STATE_DIR/watchdog.log"
  return 0
}

# ---------------------------------------------------------------- 導入
cmd_install() {
  need_root "$@"
  local start=1 wd=1 skipdocker=0
  for a in "${@:2}"; do
    case "$a" in
      --no-start) start=0 ;; --no-watchdog) wd=0 ;; --skip-docker) skipdocker=1 ;;
      *) die "不明なオプション: $a(--no-start / --no-watchdog / --skip-docker)" ;;
    esac
  done
  mkdir -p "$BASE_DIR"
  [ -f "$ENV_FILE" ] || { write_default_env; info "設定ファイルを作りました: $ENV_FILE"; }
  load_env
  [ "$skipdocker" -eq 1 ] || install_docker
  ensure_docker_running
  ln -sf "$SCRIPT_PATH" "$BIN_LINK"
  setup_firewall
  prepare_mod_config
  if ! ls "$DATA_DIR"/mods/*.jar >/dev/null 2>&1; then
    warn "MODのjarがまだありません。$DATA_DIR/mods/ に競馬MODのjarを置くか、keiba-server update-mod <jar> を使ってください(今のままでも、素のNeoForgeサーバーとして起動できます)"
  fi
  if [ -z "$OPS" ]; then warn "OPS(管理人のユーザー名)が空です。$ENV_FILE の OPS に入れて keiba-server recreate、または起動後に keiba-server console で op <名前> を実行してください(営業時間外に入れるのはOPだけです)"; fi
  if [ "$wd" -eq 1 ]; then cmd_watchdog_install "$@"; fi
  if [ "$start" -eq 1 ]; then cmd_start; fi
  say ""
  info "できました。よく使うコマンド:"
  say "  keiba-server status | logs | console | web | start | stop | restart | backup"
  say "  設定: $ENV_FILE  (変えたら keiba-server recreate)"
}

cmd_uninstall() {
  need_root "$@"
  load_env
  docker rm -f "$CONTAINER_NAME" >/dev/null 2>&1 || true
  cmd_watchdog_remove "$@"
  rm -f "$BIN_LINK"
  info "コンテナと監視を消しました(ワールドなどのデータは $DATA_DIR に残してあります。要らなければ手で消してください)"
}

usage() { sed -n '2,15p' "$SCRIPT_PATH" | sed 's/^# \{0,1\}//'; }

main() {
  local c="${1:-help}"
  case "$c" in
    install) cmd_install "$@" ;;
    start) cmd_start ;;
    stop) cmd_stop ;;
    restart) cmd_restart ;;
    recreate) cmd_recreate ;;
    status) cmd_status ;;
    logs) cmd_logs "$@" ;;
    console) cmd_console ;;
    web) cmd_web ;;
    backup) cmd_backup ;;
    update-mod) cmd_update_mod "$@" ;;
    watchdog-install) cmd_watchdog_install "$@" ;;
    watchdog-remove) cmd_watchdog_remove "$@" ;;
    watchdog-status) cmd_watchdog_status ;;
    watchdog-run) cmd_watchdog_run ;;
    uninstall) cmd_uninstall "$@" ;;
    help|-h|--help) usage ;;
    *) usage; exit 1 ;;
  esac
}

main "$@"
