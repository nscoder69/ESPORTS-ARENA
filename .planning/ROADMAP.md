# Roadmap: Esports Arena — Arena Feature

## Overview

Deliver the complete multi-round Arena tournament system across five clean phases—starting with isolated database schema, CRUD, poster uploads, and wallet-backed registration; moving through the round calculator, seeded Fisher-Yates shuffle/filler/challenge generator, and scoring/elimination engines; then building the Admin Arena Manager, Home top poster showcase, Player Arena portal, real-time notifications, and full JUnit simulation & build verification without affecting any existing Esports Arena feature.

## Phases

- [x] **Phase 1: Schema, Arena CRUD, Poster Upload & Registration** — `V21` Flyway schema, JPA entities, state machine, audit log, poster storage, and wallet-integrated Solo/Duo/Squad registration/withdrawal.
- [x] **Phase 2: Mode Wizard, Round Calculator & Shuffle/Lobby Engine** — Post-close mode selection, live round/warning calculator, seeded Fisher-Yates + 500-plan repeat minimizer, balanced Full Map lobbies, and Clash Squad filler/challenge matching with pessimistic DB locking.
- [x] **Phase 3: Scoring, Verification, Standings, Elimination & Rollback** — Configurable CS & Full Map scoring, submit/verify/dispute/forfeit queue, tie-breakers, Full Map & CS elimination criteria + overrides + final lobby playout, round rollback, and notifications.
- [x] **Phase 4: Admin Dashboard Arena Manager UI** — Integrated `Arenas` tab in `AdminDashboard` with Create/Edit + Poster upload, Registrations manager, Mode Wizard, Round Manager, Result/Verification forms, Advancement Review, and Audit Log.
- [x] **Phase 5: Home Poster Showcase, Player Arena Portal & Tests** — Conditional top-of-Home Arena poster showcase (hidden when none published), `/arenas` & `/arenas/:id` player portal, JUnit simulation/unit tests (`7..100` teams), full build verification, and `APPLICATION_REFERENCE.md` sync.

## Phase Details

### Phase 1: Schema, Arena CRUD, Poster Upload & Registration
**Goal**: Admins can create/edit/publish/cancel Arenas with posters and registration windows, and verified players/teams can register or withdraw with wallet fee deductions and refunds.
**Depends on**: Existing platform (`V1–V20`, Wallet, User, Team, Notification, FileUpload)
**Requirements**: ARENA-01, ARENA-02, ARENA-03, ARENA-04, REG-01, REG-02, REG-03
**Success Criteria**:
  1. `V21__create_arena_schema.sql` defines all 9 `arena_*` tables without altering existing tables (`tournaments`, etc.).
  2. Admin/Super Admin can create an Arena (including poster upload stored persistently via `FileUploadService`) in `DRAFT` or `REGISTRATION_OPEN`, transition states validly, and view audit entries in `arena_audit_log`.
  3. Solo one-tap and Duo/Squad team registrations validate verified profiles, team sizes, no duplicate player across teams in the same Arena, deduct `entryFee` from Wallet (`ARENA_*`), and refund idempotently on withdraw/cancel (`ARENA_REFUND_*`).
  4. `GET /api/v1/arenas/public/home` returns only non-draft, non-cancelled Arenas (empty list when none exist).
**Plans**: 2 plans

Plans:
- [ ] 01-01: Flyway `V21` migration, all 9 JPA entities + repositories, JSON config POJOs & defaults, and audit logging helper
- [ ] 01-02: Arena CRUD + poster upload (`FileUploadService`), state machine, registration/withdrawal/auto-cancel service + controller

### Phase 2: Mode Wizard, Round Calculator & Shuffle/Lobby Engine
**Goal**: After registration closes, Admin can preview rounds/warnings, lock in Clash Squad or Full Map mode, and deterministically generate anti-repeat rounds/lobbies/filler/challenge matches under a DB lock.
**Depends on**: Phase 1
**Requirements**: CALC-01, CALC-02, SHUF-01, SHUF-02, SHUF-03
**Success Criteria**:
  1. `select-mode` fails unless Arena is `REGISTRATION_CLOSED` and Admin-authorized; calculator returns exact lobby/match/round previews and warnings.
  2. Seeded Fisher-Yates shuffle evaluates ~500 plans against `met_before_snapshot` and exposure counts, persists `shuffle_seed` + `met_before_snapshot`, and reproduces identically from the same seed.
  3. Full Map lobbies differ by at most 1 team and never contain 1 team; Clash Squad handles odd N cleanly with filler match (Point-based, `counts_for_team_id` only) or challenge match (Elimination, challenged winner <= 1/arena, rest gap enforced).
  4. Concurrent `generateRound` / `completeRound` calls serialize cleanly via pessimistic DB lock.
**Plans**: 2 plans

Plans:
- [ ] 02-01: Round Calculator service + Mode Selection (`CLASH_SQUAD` / `FULL_MAP`)
- [ ] 02-02: Seeded Fisher-Yates + 500-plan `metBefore` + exposure balancer + filler/challenge/lobby generator with `PESSIMISTIC_WRITE` locking

### Phase 3: Scoring, Verification, Standings, Elimination & Rollback
**Goal**: Admins can enter, verify, dispute, forfeit, and edit/roll back match results; compute decimal standings & tie-breakers; run Point-based or Elimination progression (playing Full Map final lobby to Champion); and emit real-time notifications.
**Depends on**: Phase 2
**Requirements**: SCORE-01, SCORE-02, ELIM-01, ELIM-02, NOTIF-01
**Success Criteria**:
  1. Clash Squad scoring calculates `2` Win / `0.5` close loss (>=3 rounds) / `0`, enforces `4-4` decider input, and ignores filler exhibition team points; Full Map applies placement table + kill points.
  2. Result verification locks rows and updates `arena_standings`; editing verified results auto-recomputes standings (blocked once next round is generated unless explicit `rollbackRound` runs).
  3. Elimination evaluates combined criteria (`top_n_per_lobby`, `top_n_by_kills_overall`, `winners_only`), proposes advancing teams, accepts admin override with mandatory reason logged, marks others `ELIMINATED`, and schedules Full Map final lobby when `survivors <= lobbySize`.
  4. Match Room ID & Password endpoints return credentials strictly to that match's active (non-eliminated) participants, and STOMP/DB notifications fire for all lifecycle milestones.
**Plans**: 2 plans

Plans:
- [ ] 03-01: Scoring engine, result entry/verification/dispute/forfeit/edit/rollback, standings & tie-breaker engine
- [ ] 03-02: Elimination criteria engine, advancement override/confirm, final lobby completion, secure per-match room credentials & real-time notifications

### Phase 4: Admin Dashboard Arena Manager UI
**Goal**: Admins and Super Admins have a complete FIRE & SHADOW UI inside `AdminDashboard` to create/manage Arenas with posters, registrations, mode selection, rounds, results, overrides, and audit logs.
**Depends on**: Phase 3
**Requirements**: UI-ADMIN-01
**Success Criteria**:
  1. `AdminDashboard.tsx` displays an `Arenas` tab matching FIRE & SHADOW styling without altering any existing tab's design or functionality.
  2. Admins can create/edit an Arena with image poster preview & upload, inspect/export registrations, open/close registration, and run Mode Selection Wizard with live preview.
  3. Round Manager displays lobby/match cards (Filler/Challenge badges), per-match Room ID/PWD forms, auto-previewing Clash Squad (`4-4` decider) & Full Map result entry + verification/dispute/rollback controls, Advancement Review override modal, Leaderboard, and Audit Log.
**Plans**: 2 plans

Plans:
- [ ] 04-01: `arenaService.ts` TypeScript client + Admin Arena List/Create/Edit Modal (w/ Poster upload) + Registrations & Mode Wizard UI
- [ ] 04-02: Admin Arena Round Manager (Matches, Room Creds, CS/FM Scoring & Verification, Rollback, Elimination Advancement Review, Leaderboard & Audit Log)

### Phase 5: Home Poster Showcase, Player Arena Portal & Tests
**Goal**: Published Arenas showcase at the top of Home with the Admin's poster (and stay invisible until published), players get complete `/arenas` & `/arenas/:id` workflows, all automated simulation/unit tests and builds pass, and `APPLICATION_REFERENCE.md` is updated.
**Depends on**: Phase 4
**Requirements**: UI-HOME-01, UI-PLAYER-01, TEST-01
**Success Criteria**:
  1. Home page shows zero Arena UI when no active/published Arenas exist; when >= 1 exists, displays a FIRE & SHADOW Poster Showcase above Battleground Selection cards using Admin's poster.
  2. Players can browse `/arenas`, register/withdraw on `/arenas/:id` (Solo 1-tap or Duo/Squad roster picker), view `My Match` + private Room ID/PWD, view Leaderboard (`Overall`, `Per Round`, `Remaining`), and see read-only `Eliminated in Round X` state when eliminated.
  3. Backend JUnit tests (`7, 13, 25, 37, 50, 100` team simulations, scoring, elimination, permissions, concurrency) pass alongside `mvn test package`, `oxlint` (`0` warnings), and `tsc -b && vite build`.
  4. `APPLICATION_REFERENCE.md` accurately documents all new Arena tables, endpoints, services, components, and routes.
**Plans**: 2 plans

Plans:
- [ ] 05-01: Conditional Top-of-Home Arena Poster Showcase + Navbar link + Player `/arenas` & `/arenas/:id` portal UI
- [ ] 05-02: JUnit 5 scoring, elimination, shuffle simulation (`7..100` teams), permission & concurrency tests + full verification + `APPLICATION_REFERENCE.md` sync

## Progress

| Phase | Plans Complete | Status | Completed |
|-------|----------------|--------|-----------|
| 1. Schema, Arena CRUD, Poster Upload & Registration | 2/2 | Complete | 2026-12-18 |
| 2. Mode Wizard, Round Calculator & Shuffle/Lobby Engine | 2/2 | Complete | 2026-12-18 |
| 3. Scoring, Verification, Standings, Elimination & Rollback | 2/2 | Complete | 2026-12-18 |
| 4. Admin Dashboard Arena Manager UI | 2/2 | Complete | 2026-12-18 |
| 5. Home Poster Showcase, Player Arena Portal & Tests | 2/2 | Complete | 2026-12-18 |
