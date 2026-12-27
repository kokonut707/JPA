# 서버 운영 가이드

AWS EC2에서 이 프로젝트를 운영하면서 실제로 한 작업과 확인한 내용을 정리한 문서입니다. [English version](operations-guide.en.md)

## 1. 구성

| 항목 | 내용 |
|---|---|
| 서버 | AWS EC2 `t3.micro` (메모리 1GB), Ubuntu 24.04 LTS, 서울 리전 |
| 실행 방식 | Docker Compose: `app`(Spring Boot)과 `mysql`(MySQL 8.0) 컨테이너 |
| 접속 | SSH 키 인증 (비밀번호 로그인 없음) |
| 열린 포트 | 22(SSH)와 8080(앱): 관리자 IP에서만 허용. 3306(MySQL)은 열지 않음 |
| 서버 시각 | UTC (한국 시간보다 9시간 늦음). 로그를 볼 때 주의 |

## 2. 접속

```bash
ssh -i <키 파일 경로> ubuntu@<서버 퍼블릭 IP>
```

- 키 파일은 저장소와 클라우드 동기화 폴더(OneDrive 등) 밖에 보관합니다. 분실하면 다시 받을 수 없습니다.
- 집 IP가 바뀌면 접속이 막힙니다. AWS 콘솔의 보안 그룹에서 SSH와 8080 규칙의 소스를 새 IP로 고칩니다.
- 인스턴스를 중지했다가 켜면 퍼블릭 IP가 바뀝니다.

## 3. 서버 초기 설정 (한 번만)

메모리가 1GB라 Gradle 빌드 중 프로세스가 강제 종료될 수 있어 스왑을 추가했습니다.

```bash
sudo apt update && sudo apt upgrade -y

# 스왑 2GB
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
free -h            # Swap 줄이 약 2.0Gi면 정상

# Docker
sudo apt install -y docker.io docker-compose-v2
sudo systemctl enable --now docker
sudo usermod -aG docker ubuntu      # 다시 로그인해야 적용
docker run --rm hello-world
```

## 4. 배포와 업데이트

처음 배포할 때는 서버에서 비밀값을 새로 만들어 `.env`에 넣습니다. 개발용 값을 재사용하지 않습니다.

```bash
git clone https://github.com/kokonut707/JPA.git shop
cd shop

cat > .env <<EOF
MYSQL_ROOT_PASSWORD=$(openssl rand -hex 16)
MYSQL_DATABASE=shop
MYSQL_USER=shop
MYSQL_PASSWORD=$(openssl rand -hex 16)
APP_JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n=' | tr '+/' '-_')
EOF
chmod 600 .env

docker compose up -d --build
```

코드를 업데이트할 때는 다음과 같이 합니다.

```bash
cd ~/shop
git pull
docker compose up -d --build
docker compose ps
```

- `.env`의 내용을 화면에 출력하거나 채팅·이슈에 붙이지 않습니다.
- 첫 실행에서는 빈 DB에 Flyway가 마이그레이션을 처음부터 적용합니다(로그에 `Successfully applied 2 migrations`).

## 5. 상태 점검

수동 점검:

```bash
docker compose ps                         # 두 컨테이너가 Up, mysql은 healthy
curl http://localhost:8080/api/health     # {"success":true,"data":"UP",...}
docker compose logs --tail 50 app         # 앱 로그
free -h                                   # 메모리와 스왑
df -h /                                   # 디스크
```

자동 점검: `ops/healthcheck.sh`가 5분마다 앱 health, 컨테이너 상태, 디스크(80% 이상 경고), 사용 가능 메모리(100MB 미만 경고)를 확인해 `~/healthcheck.log`에 한 줄씩 남깁니다.

```bash
chmod +x ops/healthcheck.sh
./ops/healthcheck.sh; echo "exit=$?"        # 0이면 정상, 1이면 FAIL

# 5분마다 자동 실행 등록
(crontab -l 2>/dev/null; echo '*/5 * * * * /home/ubuntu/shop/ops/healthcheck.sh') | crontab -
tail ~/healthcheck.log
```

로그 예시(서버 시각 UTC):

```
2026-12-27 11:11:14 status=OK disk=40% mem_available=301MB problems=[]
2026-12-27 11:11:34 status=FAIL disk=40% mem_available=499MB problems=[app-health shop-app:exited]
2026-12-27 11:15:01 status=OK disk=40% mem_available=262MB problems=[]
```

## 6. 장애 대응 예시: 앱 컨테이너가 멈춘 경우

점검 스크립트가 감지하는지 확인하려고 앱 컨테이너를 일부러 중지해 보았습니다.

1. `docker stop shop-app`으로 앱을 중지하고 `./ops/healthcheck.sh`를 실행하면 `status=FAIL`, `problems=[app-health shop-app:exited]`가 기록되고 종료 코드가 1입니다.
2. 원인 확인: `docker compose ps`로 상태를 보고, `docker compose logs --tail 100 app`으로 종료 직전 로그를 확인합니다.
3. 복구: `docker start shop-app` 또는 `docker compose up -d`. 이후 다음 주기에 로그가 `OK`로 돌아오는 것을 확인했습니다.

## 7. 자주 겪는 문제

| 증상 | 원인과 해결 |
|---|---|
| `docker compose up`에서 `ports are not available ... 3306` | 개발 PC에서 3306을 이미 쓰는 프로세스가 있음. `docker ps -a`로 이전 컨테이너를 확인해 `docker compose down` 후 다시 실행. 로컬 MySQL이 쓰고 있으면 그것을 끄거나 compose의 호스트 포트를 바꿈 |
| SSH에서 `Identity file ... not accessible`, `Permission denied (publickey)` | 키 파일 경로가 틀림. 전체 경로를 지정. Windows에서는 `icacls`로 키 파일 권한을 본인만 읽을 수 있게 제한 |
| PowerShell에서 curl로 JSON을 보내면 `Invalid input` | 따옴표 처리 차이로 본문이 깨짐. `Invoke-RestMethod`를 쓰거나 Git Bash에서 실행 |
| `docker compose`가 `APP_JWT_SECRET` 값이 필요하다며 시작하지 않음 | 개발용 키가 배포되는 것을 막는 의도된 동작. `.env`에 32바이트 이상의 값을 추가 |
| 메모리가 작은 서버에서 빌드가 `Killed`로 끝남 | 스왑을 추가(3번 참고). 그래도 부족하면 인스턴스 유형을 키움 |

## 8. 보안 메모

- 키 파일, `.env`, 비밀번호는 저장소·이슈·채팅에 올리지 않습니다. `.env`는 `.gitignore`와 `.dockerignore`에 들어 있습니다.
- 보안 그룹은 필요한 포트만 관리자 IP로 제한합니다. DB 포트는 외부에 열지 않고, 컨테이너 호스트 포트도 `127.0.0.1`에만 바인딩합니다.
- 앱 컨테이너는 root가 아닌 전용 사용자로 실행합니다.
- 사용하지 않을 때는 인스턴스를 중지해 비용을 줄입니다. 예산 알림을 설정해 두었습니다.

## 9. 한계와 다음 단계

- 점검 결과는 로그로만 남고 알림(이메일, 메신저)은 보내지 않습니다.
- 로그 파일은 순환(logrotate)하지 않습니다. 하루 약 288줄이라 당분간은 문제없지만, 오래 운영하면 설정이 필요합니다.
- HTTP만 사용하며 TLS가 없습니다. DB는 같은 서버의 컨테이너라 백업이 없습니다.
- 배포는 수동입니다. 이미지 레지스트리와 CD 파이프라인은 없습니다.
- 데모 서버는 비용 때문에 상시 운영하지 않습니다. 검증이 끝나면 인스턴스를 중지하거나 종료하고, 필요할 때 이 가이드의 절차로 다시 만듭니다.
