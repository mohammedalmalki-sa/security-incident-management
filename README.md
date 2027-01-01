# Defense Desk — Security Incident Management

A local browser-based incident case management application developed with Java, JDBC and SQLite. It models the work of a defensive analyst from initial intake through triage, investigation, containment and closure.

## Capabilities

- Create an incident with severity, description and automatically assigned identifier.
- Review a prioritized incident queue and active case count.
- Enforce permitted case lifecycle transitions; require an analyst rationale.
- Record evidence references and analyst notes without uploading or exposing the underlying evidence.
- Maintain an append-only application audit timeline, committed atomically with case state changes.
- Persist data in a relational SQLite database.

## Run locally

Requirements: Java 17+ JDK and Maven 3.9+.

```bash
mvn test
mvn exec:java -Dexec.args="incidents.db 8080"
```

Open **http://127.0.0.1:8080**. Stop with Ctrl+C. The database is created automatically and ignored by Git.

### Example investigation

1. Open a synthetic high-severity case: “Repeated failed authentication”.
2. Review the synthetic event, move the case to TRIAGED and document the rationale.
3. Move to INVESTIGATING; record an evidence reference such as the JSONL filename and a calculated SHA-256 digest.
4. Record findings and a simulated response; transition to CONTAINED and CLOSED.

## Data and architecture

```mermaid
flowchart LR
  U[Local analyst] --> W[Java HTTP interface]
  W --> S[Case workflow and validation]
  S --> D[(SQLite incidents)]
  S --> A[(SQLite audit timeline)]
```

Prepared SQL statements, output escaping, CSRF protection, restricted loopback binding, Host validation, body-size limits, and security response headers are built into the implementation.

## Scope and limitations

This is a **single-analyst, localhost-only educational system**, not a deployed enterprise case management service. It intentionally omits account authentication, role-based multi-user authorization, encrypted evidence storage, and automatic containment. The audit table is append-only through the application but is not tamper-proof against a person with database access. It does not retrieve or upload evidence files. Do not expose it to the internet or enter real sensitive incident data. Integrate a production identity provider, access control, immutable audit storage and an authenticated API before broader deployment.

## Testing

JUnit tests exercise persistence, case transitions, audit atomicity, prepared statements, output escaping, and validation. GitHub Actions runs Maven tests when changes are pushed.

## HTTP validation

The application rejects duplicate/empty form parameters, requires the exact supported media type (optional parameters allowed), and returns no-store headers for redirects. The HTTP integration tests use an ephemeral loopback port and a temporary SQLite database, and cover invalid CSRF tokens, wrong content type, duplicate parameters, oversized input, successful case creation, escaped output, disallowed transitions and audit entries.

Run `mvn test` to reproduce the store and HTTP suites. Do not expose the local service publicly; the shared per-process CSRF token does not provide multi-user authentication.

**Practice task:** open a synthetic case, preserve the alert reference and evidence digest, distinguish the observed signal from assumptions, and document the decision in an investigation report.

Initial implementation and this refresh are AI-assisted. Independent student review and demonstration remain learning milestones.
