#!/bin/bash
# Gizli Şehir — sunum/demo öncesi tek komut:
#   1) backend'i başlatır (zaten çalışıyorsa dokunmaz) ve yanıt verdiğini doğrular
#   2) emülatör açık değilse açar ve tamamen açılmasını bekler
#   3) 127.0.0.1:8000 -> bilgisayar yönlendirmesini (adb reverse) kurar
#   4) uygulamayı açar
# Çalıştırma: ./start_demo.sh            (başka AVD için: AVD=Ad ./start_demo.sh)
set -u

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$SDK/platform-tools/adb"
EMULATOR="$SDK/emulator/emulator"
AVD="${AVD:-Hafif_API_34}"
APP="com.gizlisehir.app"
HEALTH="http://127.0.0.1:8000/health"
LOG="$ROOT/backend/server.log"

ok()   { printf "  \033[32m✓\033[0m %s\n" "$1"; }
fail() { printf "  \033[31m✗ %s\033[0m\n" "$1"; exit 1; }

echo "1/4 Backend"
if curl -s -m 3 "$HEALTH" >/dev/null; then
    ok "zaten çalışıyor"
else
    [ -x "$ROOT/backend/.venv/bin/uvicorn" ] || fail "backend/.venv yok. README'deki kurulum adımlarını yapın."
    [ -f "$ROOT/backend/.env" ] || fail "backend/.env yok: cp backend/.env.example backend/.env (SECRET_KEY'i değiştirin)."
    (cd "$ROOT/backend" && nohup .venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8000 >"$LOG" 2>&1 &)
    for _ in $(seq 1 30); do curl -s -m 2 "$HEALTH" >/dev/null && break; sleep 1; done
    curl -s -m 3 "$HEALTH" >/dev/null || { tail -20 "$LOG"; fail "backend açılmadı (günlük: backend/server.log)"; }
    ok "başlatıldı (günlük: backend/server.log)"
fi

echo "2/4 Emülatör"
if [ -z "$("$ADB" devices | awk 'NR>1 && $2=="device"')" ]; then
    "$EMULATOR" -list-avds | grep -qx "$AVD" || fail "'$AVD' adlı emülatör yok. Mevcutlar: $("$EMULATOR" -list-avds | tr '\n' ' ')"
    nohup "$EMULATOR" -avd "$AVD" -no-boot-anim >/dev/null 2>&1 &
    echo "    açılıyor ($AVD)…"
fi
"$ADB" wait-for-device
for _ in $(seq 1 90); do
    [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
    sleep 2
done
[ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] || fail "emülatör 3 dakikada açılmadı"
ok "hazır"

echo "3/4 Port yönlendirmesi"
"$ADB" reverse tcp:8000 tcp:8000 >/dev/null || fail "adb reverse kurulamadı"
"$ADB" reverse --list | grep -q "tcp:8000" || fail "yönlendirme görünmüyor"
ok "emülatördeki 127.0.0.1:8000 -> bu bilgisayar"

echo "4/4 Uygulama"
if "$ADB" shell pm path "$APP" >/dev/null 2>&1; then
    BEFORE=$(wc -l <"$LOG" 2>/dev/null || echo 0)
    "$ADB" shell am start -n "$APP/.MainActivity" >/dev/null
    ok "açıldı"
    # Uygulamanın gerçekten backend'e ulaştığını günlükten doğrula (backend bu betikle açıldıysa)
    if [ -f "$LOG" ]; then
        for _ in $(seq 1 15); do
            tail -n +"$((BEFORE + 1))" "$LOG" | grep -q "HTTP/1.1\" 200" && { ok "uygulama backend'e bağlandı"; break; }
            sleep 1
        done
    fi
else
    echo "    Uygulama kurulu değil: Android Studio'da ▶ Run'a basın (derleme türü: demo)."
fi
echo "Hazır. Durdurmak için: pkill -f 'uvicorn app.main:app'"
