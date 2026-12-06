# Deployment Guide — Tender Intelligence System (TIS)

This guide covers building, configuring, starting, operating, and troubleshooting the containerized Tender Intelligence System (`Java 21` / `Spring Boot 3.5.16`) with PostgreSQL persistence and persistent document upload storage.

---

## 1. Prerequisites

- **Docker Engine** (`24+`) and **Docker Compose v2** (`docker compose`)
- **Host Resources:** Recommended minimum `2 vCPU`, `4 GB RAM` (JVM `MaxRAMPercentage=75.0`), and sufficient disk space for PostgreSQL volume `tis_pgdata` plus uploaded tender files in `tis_uploads`
- *(Optional for local non-container builds)* JDK 21+ and Apache Maven 3.9+
- *(Deployment network)* Do **not** expose port `8080` directly to untrusted public networks; deploy behind a TLS-terminating, authenticated, and rate-limited reverse proxy / API gateway (see **Section 13**).

---

## 2. Repository Setup

```bash
git clone <repository-url> tender-intelligence-system
cd tender-intelligence-system
```

Verify the repository includes [Dockerfile](Dockerfile), [docker-compose.yml](docker-compose.yml), [.dockerignore](.dockerignore), [.env.example](.env.example), and [src/main/resources/application-prod.yml](src/main/resources/application-prod.yml).

---

## 3. Environment Variable Configuration

Create a local environment file from `.env.example`:

```bash
cp .env.example .env
```

Edit `.env` and replace all placeholder credentials (**never commit `.env` to Git**; `.gitignore` ignores it):

| Variable | Required | Default / Example | Purpose |
|---|---|---|---|
| `POSTGRES_DB` | Yes | `tender_intelligence` | PostgreSQL database name |
| `POSTGRES_USER` | **Yes (no default)** | `replace_with_db_user` | PostgreSQL role used by Compose & Spring Boot (`SPRING_DATASOURCE_USERNAME`) |
| `POSTGRES_PASSWORD` | **Yes (no default)** | `replace_with_strong_db_password` | PostgreSQL password (`SPRING_DATASOURCE_PASSWORD`); Compose & `prod` profile fail fast if unset |
| `SPRING_PROFILES_ACTIVE` | Recommended | `prod` | Activates `application-prod.yml` (strict env credentials, `validate` DDL, non-leaking errors) |
| `APP_PORT` | No | `8080` | Host port mapped to container port `8080` |
| `TIS_STORAGE_BASE_PATH` | No | `/var/lib/tis/uploads` | Upload root inside `app` container, backed by named volume `tis_uploads` |
| `TIS_MULTIPART_MAX_FILE_SIZE` | No | `100MB` | Spring multipart single-file ceiling |
| `TIS_MULTIPART_MAX_REQUEST_SIZE` | No | `250MB` | Spring multipart batch request ceiling |
| `TIS_INGESTION_MAX_FILE_SIZE_BYTES` | No | `26214400` (`25 MB`) | Application validation limit per uploaded tender document |
| `TIS_INGESTION_MAX_FILES_PER_REQUEST` | No | `30` | Max documents accepted per upload request |
| `INSTALL_OCR` | No | `true` | Docker build-arg controlling `tesseract-ocr` + `tesseract-ocr-eng` installation |
| `TIS_OCR_ENABLED` | No | `true` | Enables/disables OCR execution at runtime (`false` disables OCR cleanly) |
| `TIS_TESSERACT_COMMAND` | No | `tesseract` | Path/command name of Tesseract executable inside container |
| `TIS_OCR_LANGUAGE` | No | `eng` | Tesseract traineddata language code (`eng`, or e.g. `eng+fra` if installed) |
| `TIS_OCR_TIMEOUT_SECONDS` | No | `30` | Per-page subprocess timeout for OCR execution |
| `TIS_PDF_MIN_DIGITAL_CHARS` | No | `30` | Non-whitespace character threshold below which PDF pages trigger OCR fallback |
| `TIS_PDF_OCR_DPI` | No | `250` | Render DPI for scanned PDF page OCR |
| `DB_POOL_MAX_SIZE` / `DB_POOL_MIN_IDLE` | No | `15` / `2` | HikariCP connection pool bounds |
| `JAVA_OPTS` | No | `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 ...` | Container-aware JVM heap and headless flags |

---

## 4. Docker Image Build

Build the multi-stage image directly (includes Tesseract OCR with English language data by default):

```bash
docker compose build
```

To build a leaner image **without** Tesseract OCR packages (digital PDFs and Excel only):

```bash
docker compose build --build-arg INSTALL_OCR=false
```

And set `TIS_OCR_ENABLED=false` in `.env` so scanned pages record `OCR_UNAVAILABLE` warnings rather than invoking `tesseract`.

> **Additional OCR Language Packs:** To support non-English scanned documents in Docker, extend the `apt-get install` line in `Dockerfile` (for example `tesseract-ocr-fra`, `tesseract-ocr-deu`, `tesseract-ocr-hin`) and configure `TIS_OCR_LANGUAGE=eng+fra` in `.env`.

---

## 5. Docker Compose Startup

Start PostgreSQL and the TIS application in detached mode:

```bash
docker compose up -d
```

Startup sequencing:
1. `postgres` (`postgres:16-alpine`) initializes and runs `pg_isready` health checks.
2. `app` waits (`depends_on: postgres: condition: service_healthy`) before launching the Spring Boot JAR as non-root user `tis` (`UID 1001`).
3. On startup, Flyway executes `classpath:db/migration` (`V1` through `V5`) and Hibernate validates entity mappings (`ddl-auto: validate`).

*(Optional local JAR test without Docker against an existing local PostgreSQL instance)*:

```bash
SPRING_PROFILES_ACTIVE=prod \
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/tender_intelligence \
SPRING_DATASOURCE_USERNAME=<user> \
SPRING_DATASOURCE_PASSWORD=<password> \
java -jar target/tender-intelligence-system-0.1.0-SNAPSHOT.jar
```

---

## 6. Database Initialization & Flyway Migrations

Flyway is enabled in both base configuration and `application-prod.yml` (`spring.flyway.enabled: true`, `baseline-on-migrate: false`):
- `V1__create_tender_and_document_tables.sql` — `tenders`, `tender_documents`
- `V2__add_processing_and_extraction_tables.sql` — `source_references`, `extracted_contents`, document processing tracking
- `V3__create_pump_extraction_tables.sql` — `pump_requirements`, `pump_parameters`, `extracted_values`, `validation_warnings`
- `V4__create_corrigendum_and_resolution_tables.sql` — `corrigenda`, `amendment_items`, `resolution_decisions`
- `V5__create_bid_conditions_tables.sql` — `bid_conditions`, `bid_document_requirements`

Hibernate runs strictly in `validate` mode and never auto-creates or alters tables.

---

## 7. Application Health Verification

Check Compose container states:

```bash
docker compose ps
```

Verify Actuator health (confirms JVM liveness + PostgreSQL DB pool + disk space without exposing internal metadata):

```bash
curl -fsS http://localhost:8080/actuator/health
# Expected: {"status":"UP"}
```

Verify custom REST health endpoint:

```bash
curl -fsS http://localhost:8080/api/v1/health
# Expected: {"status":"UP","service":"tender-intelligence-system","version":"0.1.0-SNAPSHOT","timestamp":"..."}
```

---

## 8. Upload Storage Persistence

Uploaded tender files (`PDF`, `XLSX`, `XLS`, `PNG`, `JPG`, `JPEG`) are persisted outside container ephemeral layers in Docker named volume `tis_uploads` mounted at `/var/lib/tis/uploads`:
- `app` runs as `tis:tis` (`UID 1001`), owning `/var/lib/tis/uploads` inside the image so named volume initialization inherits correct write permissions.
- Rebuilding or recreating the `app` container (`docker compose up -d --force-recreate app`) preserves both uploaded binaries (`tis_uploads`) and database records (`tis_pgdata`).
- **Host Bind Mount Note:** If replacing `tis_uploads` with a host path (e.g., `./host-uploads:/var/lib/tis/uploads`), ensure the host directory is writable by UID `1001` (`chown -R 1001:1001 ./host-uploads`).

---

## 9. Log Inspection

Stream application and PostgreSQL logs:

```bash
docker compose logs -f app
docker compose logs -f postgres
```

Production logging (`application-prod.yml`) runs at `INFO` level with Hibernate SQL logging disabled (`org.hibernate.SQL: WARN`) and `server.error.include-stacktrace: never` so internal stack traces, JDBC URLs, and credentials are not leaked in HTTP error responses.

---

## 10. Restart & Shutdown Procedures

Graceful stop (`server.shutdown: graceful`, `30s` shutdown phase timeout) keeping volumes intact:

```bash
docker compose stop
```

Stop and remove containers while preserving `tis_pgdata` and `tis_uploads`:

```bash
docker compose down
```

Restart after configuration or image updates:

```bash
docker compose up -d --build
```

*(Destructive wipe — deletes all persisted database rows and uploaded documents; use only when resetting a non-production environment)*:

```bash
docker compose down -v
```

---

## 11. Backup & Restore Considerations

PostgreSQL (`tis_pgdata`) and stored document binaries (`tis_uploads`) must be backed up **together** because `tender_documents.storage_key` references files on disk:

1. **PostgreSQL logical backup:**
   ```bash
   docker compose exec -T postgres pg_dump -U "$POSTGRES_USER" -Fc "$POSTGRES_DB" > tis_backup_$(date +%F).dump
   ```
2. **Uploads volume backup:**
   ```bash
   docker run --rm -v tender-intelligence-system_tis_uploads:/data:ro -v "$(pwd)":/backup alpine tar czf /backup/tis_uploads_$(date +%F).tar.gz -C /data .
   ```
3. **Restore:** Restore PostgreSQL dump with `pg_restore` and extract `tis_uploads` archive into the target volume before starting `app`.

---

## 12. Common Deployment Errors & Troubleshooting

| Symptom | Likely Cause | Resolution |
|---|---|---|
| `POSTGRES_USER is required` / `Could not resolve placeholder 'SPRING_DATASOURCE_PASSWORD'` | Missing `.env` file or empty required DB variables in `prod` profile | Copy `.env.example` to `.env` and populate `POSTGRES_USER` and `POSTGRES_PASSWORD` |
| `app` fails healthcheck during Flyway migration | Slow cold PostgreSQL startup exceeding `start_period: 40s` or schema drift | Check `docker compose logs postgres app`; verify clean database or valid prior `V1–V5` state |
| `Permission denied` writing to `/var/lib/tis/uploads` | Host bind mount used instead of named volume with root-only host ownership | Use named volume `tis_uploads` or `chown -R 1001:1001 <host-dir>` |
| `OCR_UNAVAILABLE` warnings on scanned PDF pages | Container built with `INSTALL_OCR=false`, `TIS_OCR_ENABLED=false`, or missing language pack | Build with `INSTALL_OCR=true` (default), verify `TIS_OCR_ENABLED=true`, and install required `tesseract-ocr-<lang>` package |
| `413 Payload Too Large` on multipart upload | Payload exceeds `100MB` / `250MB` or `TIS_INGESTION_MAX_FILE_SIZE_BYTES` (`25 MB`) | Adjust `TIS_MULTIPART_MAX_*` and `TIS_INGESTION_MAX_FILE_SIZE_BYTES` within memory limits |

---

## 13. Production Security Restrictions & Limitations

1. **No Built-In Application Authentication / Authorization:** All REST endpoints are currently unauthenticated. **Never expose this service directly to the public internet.** Deploy behind a TLS-terminating reverse proxy or API gateway enforcing authentication (OAuth2/OIDC/JWT/mTLS) and role-based access control.
2. **No Application-Level Rate Limiting:** Enforce upload, extraction, and report-export rate limits at your ingress/API gateway to protect CPU, memory, OCR subprocess capacity, and storage.
3. **Single-JVM In-Process Locks:** Concurrent extraction/resolution serialization uses in-memory `ReentrantLock` maps per tender. Scale vertically inside one instance (`replicas: 1`) unless migrating locking to PostgreSQL advisory locks / distributed coordination in a future phase.
4. **Unsupported Document Formats:** Microsoft Word (`.doc` / `.docx`) ingestion is unsupported (`IngestionStatus.UNSUPPORTED`); supported formats are `PDF`, `XLSX`, `XLS`, `PNG`, and `JPG`/`JPEG`.
5. **Local Verification Scope:** On this development workstation, Docker CLI, PostgreSQL, and Tesseract CLI were not installed locally; therefore automated tests verified compilation, JAR packaging, `application-prod.yml` loading, and H2 PostgreSQL-mode execution, while actual container runtime and live PostgreSQL startup require execution in a Docker/PostgreSQL-enabled environment.
