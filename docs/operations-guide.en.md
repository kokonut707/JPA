# Server Operations Guide

This document records what I actually did and verified while running this project on AWS EC2. [한국어 버전](operations-guide.md)

## 1. Setup

| Item | Details |
|---|---|
| Server | AWS EC2 `t3.micro` (1 GB RAM), Ubuntu 24.04 LTS, Seoul region |
| Runtime | Docker Compose: an `app` (Spring Boot) container and a `mysql` (MySQL 8.0) container |
| Access | SSH key authentication (no password login) |
| Open ports | 22 (SSH) and 8080 (app), allowed only from the administrator's IP. 3306 (MySQL) is not opened |
| Server time | UTC (9 hours behind Korea time). Keep this in mind when reading logs |

## 2. Connecting

```bash
ssh -i <path to key file> ubuntu@<server public IP>
```

- Keep the key file outside the repository and outside cloud-synced folders such as OneDrive. It cannot be downloaded again if lost.
- If my home IP changes, access is blocked. Update the source of the SSH and 8080 rules in the AWS security group.
- The public IP changes when the instance is stopped and started again.

## 3. First-time server setup

The instance has 1 GB of memory, so I added swap to keep the Gradle build from being killed.

```bash
sudo apt update && sudo apt upgrade -y

# 2 GB swap
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
free -h            # the Swap line should show about 2.0Gi

# Docker
sudo apt install -y docker.io docker-compose-v2
sudo systemctl enable --now docker
sudo usermod -aG docker ubuntu      # log in again to apply
docker run --rm hello-world
```

## 4. Deploying and updating

For the first deployment, generate new secrets on the server and put them in `.env`. Do not reuse development values.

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

To update the code:

```bash
cd ~/shop
git pull
docker compose up -d --build
docker compose ps
```

- Never print the contents of `.env` or paste them into chats or issues.
- On the first run, Flyway applies the migrations from scratch to the empty database (the log shows `Successfully applied 2 migrations`).

## 5. Checking the system

Manual checks:

```bash
docker compose ps                         # both containers Up, mysql healthy
curl http://localhost:8080/api/health     # {"success":true,"data":"UP",...}
docker compose logs --tail 50 app         # application log
free -h                                   # memory and swap
df -h /                                   # disk
```

Automatic check: `ops/healthcheck.sh` runs every 5 minutes. It checks the app health endpoint, the container states, disk usage (warns at 80% or more), and available memory (warns under 100 MB), and appends one line per run to `~/healthcheck.log`.

```bash
chmod +x ops/healthcheck.sh
./ops/healthcheck.sh; echo "exit=$?"        # 0 = OK, 1 = FAIL

# run every 5 minutes
(crontab -l 2>/dev/null; echo '*/5 * * * * /home/ubuntu/shop/ops/healthcheck.sh') | crontab -
tail ~/healthcheck.log
```

Example log (server time, UTC):

```
2026-12-27 11:11:14 status=OK disk=40% mem_available=301MB problems=[]
2026-12-27 11:11:34 status=FAIL disk=40% mem_available=499MB problems=[app-health shop-app:exited]
2026-12-27 11:15:01 status=OK disk=40% mem_available=262MB problems=[]
```

## 6. Incident example: the app container stops

To confirm that the check script detects a failure, I stopped the app container on purpose.

1. After `docker stop shop-app`, running `./ops/healthcheck.sh` logged `status=FAIL` with `problems=[app-health shop-app:exited]` and exited with code 1.
2. To find the cause, look at `docker compose ps`, then at the last lines before the stop with `docker compose logs --tail 100 app`.
3. To recover, run `docker start shop-app` or `docker compose up -d`. At the next scheduled run the log returned to `OK`.

## 7. Common problems

| Symptom | Cause and fix |
|---|---|
| `docker compose up` fails with `ports are not available ... 3306` | Another process on the development PC already uses 3306. Check old containers with `docker ps -a` and run `docker compose down`, then start again. If a local MySQL uses the port, stop it or change the host port in the compose file |
| SSH shows `Identity file ... not accessible` or `Permission denied (publickey)` | The key path is wrong. Give the full path. On Windows, restrict the key file permissions to yourself with `icacls` |
| Sending JSON with curl in PowerShell returns `Invalid input` | PowerShell handles quotes differently and the body is broken. Use `Invoke-RestMethod`, or run curl in Git Bash |
| `docker compose` refuses to start and asks for `APP_JWT_SECRET` | Intended: it stops the development key from being deployed. Add a value of at least 32 bytes to `.env` |
| The build ends with `Killed` on a small server | Not enough memory. Add swap (see section 3). If it is still not enough, use a larger instance type |

## 8. Security notes

- Keep key files, `.env`, and passwords out of the repository, issues, and chats. `.env` is listed in `.gitignore` and `.dockerignore`.
- The security group allows only the needed ports, and only from the administrator's IP. The database port is not opened, and the container's host port is bound to `127.0.0.1` only.
- The app container runs as a non-root user.
- Stop the instance when it is not in use to save cost. A budget alert is configured.

## 9. Limits and next steps

- Check results are only written to a log. No alert (email or chat) is sent.
- The log file is not rotated (logrotate). At about 288 lines a day it is fine for now, but a long-running server needs it.
- Only HTTP is used (no TLS). The database is a container on the same host, so there are no backups.
- Deployment is manual. There is no image registry or CD pipeline.
- The demo server is not kept running because of cost. After verification the instance is stopped or terminated, and it can be recreated by following the steps in this guide.
