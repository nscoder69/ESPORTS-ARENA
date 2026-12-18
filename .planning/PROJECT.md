# Esports Arena — Multi-Round Arena Feature

## What This Is

An extension to the existing Esports Arena platform (Spring Boot 3.3 + Java 17 + Flyway/TiDB MySQL + React 19 + TypeScript + Tailwind "FIRE & SHADOW" theme) that adds full **Arena** multi-round tournaments alongside existing single tournaments without changing any existing tournament, wallet, auth, or UI behavior. Admins and Super Admins can create unlimited-capacity Solo/Duo/Squad Arenas with a custom poster, open/close registration, pick Clash Squad or Full Map post-close, auto-generate repeat-minimizing rounds/lobbies, score and verify matches, run Point-based or Elimination workflows, and showcase active/published Arenas at the top of the Home page.

## Core Value

Zero-regression addition of deterministic, auditable, anti-repeat multi-round Arena tournaments on top of the live Esports Arena platform—hidden from Home until an Admin/Super Admin publishes an Arena with its poster.

## Requirements

### Validated

- Existing authentication, JWT (`JwtAuthFilter`), Role/Permission checks (`ROLE_SUPER_ADMIN`, `ROLE_ADMIN`, `ROLE_PLAYER`) — see [APPLICATION_REFERENCE.md](../APPLICATION_REFERENCE.md)
- Existing single tournament CRUD, wallet balance deductions/refunds, STOMP WebSockets, PWA notifications, and "FIRE & SHADOW" theme — see [APPLICATION_REFERENCE.md](../APPLICATION_REFERENCE.md)

### Active

- [ ] Dedicated Arena Flyway schema (`V21`) and JPA entities/repositories isolated from `tournaments`
- [ ] Admin/Super Admin Arena CRUD with poster upload (`LONGTEXT`/upload), registration window, state machine (`DRAFT` -> `REGISTRATION_OPEN` -> `REGISTRATION_CLOSED` -> `MODE_SELECTED` -> `ROUND_IN_PROGRESS` <-> `ROUND_COMPLETED` -> `ARENA_COMPLETED` / `CANCELLED`), and audit log
- [ ] Solo, Duo, and Squad Arena registration & withdrawal integrated with Wallet balance deductions & idempotent refunds
- [ ] Post-close Match Mode Selection (`CLASH_SQUAD` or `FULL_MAP`) with live Round Calculator preview & validation warnings
- [ ] Seeded Fisher-Yates shuffle + 500-plan `metBefore` repeat-opponent minimizer, balanced Full Map lobby splitter, Clash Squad filler match (Point-based odd N), Clash Squad challenge match (Elimination odd N), strength-balanced seeding, and pessimistic DB lock concurrency protection
- [ ] Pluggable scoring engine (Clash Squad `2/0.5/0` + `4-4` decider; Full Map placement table + kills × kill points) with submit/verify/dispute/forfeit/edit + explicit round rollback
- [ ] Elimination criteria rule engine (`top_n_per_lobby`, `top_n_by_kills_overall`, `winners_only`, union dedup, cutoff tie-breakers), advancement proposal + override with required audit reason, and playing the Full Map final lobby to crown Champion
- [ ] Top-of-Home Arena Poster showcase (strictly hidden when 0 published non-cancelled arenas exist) matching FIRE & SHADOW theme
- [ ] Admin Dashboard `Arenas` tab (Create/Edit + Poster, Registrations, Mode Wizard, Round Manager, Result/Verification Queue, Advancement Review, Leaderboard & Audit Log) and Player `/arenas` + `/arenas/:id` UI (Register, My Match w/ strict room credential gating, Leaderboard tabs, Eliminated read-only banner)
- [ ] Real-time STOMP + in-app notifications for registration, round published, room details, match start, advancement, elimination, and finalist/champion status
- [ ] JUnit simulation tests (`7, 13, 25, 37, 50, 100` teams), scoring/elimination/concurrency/permission tests, Maven & Vite builds, and updated `APPLICATION_REFERENCE.md`

### Out of Scope

- Automated in-game result scraping/OCR or external anti-cheat telemetry — deferred per specification Section 1
- External payment gateway checkout changes beyond existing platform Wallet deductions & idempotent refunds — out of scope
- Altering existing single-tournament routes, database tables (`V1–V20`), UI cards, or workflows — explicitly forbidden

## Context

- Existing codebase is fully documented in [APPLICATION_REFERENCE.md](../APPLICATION_REFERENCE.md).
- Existing migrations stop at `V20__create_game_profile_requests.sql`; Arena schema begins at `V21`.
- Existing theme uses FIRE & SHADOW tokens (`#0B0B0F`, `#17171F`, `#20202A`, `#FF5A1F`, `#FF2020`, `#FFD700`).
- Uploaded images (avatars, QR codes) use `FileUploadService` saving Base64 data URLs in `LONGTEXT` DB columns for container ephemerality resilience (Render/Cloud).

## Constraints

- **Compatibility**: Zero breaking changes to existing `Tournament*`, `Wallet*`, `User*`, `AdminDashboard` tabs, or existing Home cards (`Full Map Tournament` / `Clash Squad Tournament`).
- **Home Visibility**: Home screen must render ZERO Arena UI when 0 non-draft, non-cancelled Arenas exist; once created/published (`status != DRAFT && status != CANCELLED`), displays at top of Home with Admin poster.
- **Tech Stack**: Java 17 / Spring Boot 3.3.0 / Flyway / TiDB MySQL; React 19 / TypeScript 6 / Vite 8 / Tailwind CSS / `@stomp/stompjs`.
- **Precision & Safety**: `DECIMAL(10,2)` (`BigDecimal`) for scores/currency (`0.5` points); server-side state machine validation and pessimistic DB lock on round generation/completion.

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Play Full Map Elimination final lobby to crown Champion | User confirmed over declaring finalists without playing final match | ✓ Locked |
| Deduct Arena entry fees from Wallet on register & auto-refund on cancel/withdraw | Integrates cleanly with existing platform Wallet & idempotent refund architecture | ✓ Locked |
| Hide `DRAFT` & `CANCELLED` on Home; show published active/completed Arenas with poster at top | User requirement: invisible until Admin/Super Admin publishes; poster hero when present | ✓ Locked |
| Use PDF Section 2.4 & 2.5 defaults (editable per arena) | Standardizes CS `2/0.5/0` (`4-4` decider) & Full Map `12/9/8/7/6 + 1/kill` out of box | ✓ Locked |
| Store Arena poster images as `LONGTEXT` data URL via `FileUploadService` | Matches avatars & UPI QR storage so Render/Docker restarts never lose uploaded posters | ✓ Adopted |

---
*Last updated: 2026-12-18 after GSD initialization from Arena Feature Implementation Plan PDF*
