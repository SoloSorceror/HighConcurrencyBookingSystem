# Changelog

Dates are the actual commit dates.

## 2026-12-21
- Added GitHub Actions CI: integration tests with Testcontainers (MySQL, Redis, Kafka, Mailpit) and a frontend build.
- README: added a project history note, wrote down the scope of the benchmarks, and replaced "saga" wording with a description of what the code actually does.

## 2026-12-05: k6 benchmarks
- Added k6 scripts (`benchmarks/`) for the read mix, the 100-user seat stampede, and concurrent checkouts, with local results in the README.

## 2026-12-04: first push to GitHub
I built the project in a local repository and pushed it as a set of module-by-module commits:
- Project setup: Spring Boot, Docker Compose (MySQL, Redis, Kafka, Mailpit), Flyway schema.
- Auth: JWT authentication and role-based access control.
- Catalog: cached catalog APIs, admin endpoints, live seat map.
- Booking: Redis Lua seat locks, hold release, compare-and-set confirmation in MySQL.
- Reliability: expiry sweeper, payment reconciler, transactional outbox poller, Kafka notifications with a dead-letter topic.
- React booking UI and admin catalog studio.
- Architecture docs and API reference.
