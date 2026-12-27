#!/usr/bin/env bash
# 서버 상태 점검 스크립트
# 앱 health, 컨테이너 상태, 디스크, 메모리를 확인하고 결과를 한 줄 로그로 남긴다.
# 문제가 있으면 종료 코드 1을 반환한다 (cron 등에서 감지 가능).
set -u

APP_URL="${APP_URL:-http://localhost:8080/api/health}"
DISK_LIMIT="${DISK_LIMIT:-80}"        # 디스크 사용률 경고 기준(%)
MEM_LIMIT_MB="${MEM_LIMIT_MB:-100}"   # 사용 가능 메모리가 이 값(MB) 아래면 경고
LOG_FILE="${LOG_FILE:-$HOME/healthcheck.log}"

status="OK"
problems=""

mark() {
  # 인자: 수준(WARN 또는 FAIL), 문제 설명. FAIL이 WARN보다 우선한다.
  if [ "$1" = "FAIL" ] || [ "$status" = "OK" ]; then
    status="$1"
  fi
  problems="$problems $2"
}

# 1. 앱 health 확인
if ! curl -fsS --max-time 5 "$APP_URL" 2>/dev/null | grep -q '"data":"UP"'; then
  mark FAIL "app-health"
fi

# 2. 컨테이너 실행 상태 확인
for name in shop-app shop-mysql; do
  state="$(docker inspect -f '{{.State.Status}}' "$name" 2>/dev/null || echo missing)"
  if [ "$state" != "running" ]; then
    mark FAIL "$name:$state"
  fi
done

# 3. 디스크 사용률 확인 (루트 파티션)
disk="$(df / --output=pcent | tail -1 | tr -dc '0-9')"
if [ "${disk:-0}" -ge "$DISK_LIMIT" ]; then
  mark WARN "disk:${disk}%"
fi

# 4. 사용 가능한 메모리 확인
mem_available="$(free -m | awk '/^Mem:/ {print $7}')"
if [ "${mem_available:-0}" -lt "$MEM_LIMIT_MB" ]; then
  mark WARN "mem-available:${mem_available}MB"
fi

echo "$(date '+%F %T') status=$status disk=${disk}% mem_available=${mem_available}MB problems=[${problems# }]" >> "$LOG_FILE"

[ "$status" = "FAIL" ] && exit 1
exit 0
