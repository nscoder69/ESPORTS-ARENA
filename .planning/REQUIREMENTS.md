# Requirements: Esports Arena — Arena Feature

**Defined:** 2026-12-18
**Core Value:** Zero-regression addition of deterministic, auditable, anti-repeat multi-round Arena tournaments—hidden from Home until an Admin/Super Admin publishes an Arena with its poster.

## v1 Requirements

### Schema, State Machine & Lifecycle

- [ ] **ARENA-01**: Flyway migration `V21__create_arena_schema.sql` creates `arenas`, `arena_teams`, `arena_team_members`, `arena_rounds`, `arena_matches`, `arena_match_participants`, `arena_match_results`, `arena_standings`, and `arena_audit_log` with `VARCHAR(36)` UUID keys and unique constraints (`one registration per player per arena`, `one result row per team per match`).
- [ ] **ARENA-02**: Admin / Super Admin can create and edit an Arena (`name`, `poster`, `description`, `entryFee`, `prizePool`, `teamType` `SOLO|DUO|SQUAD`, `regOpenAt`, `regCloseAt`, `minTeams`, `maxTeams`, `advancementType` `POINT_BASED|ELIMINATION`, `matchesPerTeam`, `lobbySize`, `finalistCount`, `restGapMinutes`, `shuffleStrategy` `RANDOM|STRENGTH_BALANCED`, `scoringConfigJson`, `rulesJson`). Editing structural fields after registration opens is guarded server-side.
- [ ] **ARENA-03**: Server-side state machine enforces valid transitions: `DRAFT -> REGISTRATION_OPEN -> REGISTRATION_CLOSED -> MODE_SELECTED -> ROUND_IN_PROGRESS <-> ROUND_COMPLETED -> ARENA_COMPLETED` (`CANCELLED` reachable from any non-completed state).
- [ ] **ARENA-04**: Admin/Super Admin actions (`create`, `edit`, `open`, `close-reg`, `select-mode`, `generate-round`, `room`, `verify`, `override`, `dispute`, `forfeit`, `rollback`, `cancel`, `delete`) are persisted to `arena_audit_log` with actor ID, action, `before_json`, `after_json`, and timestamp.

### Registration, Poster & Wallet

- [ ] **REG-01**: Players can register for an open Arena: one-tap for `SOLO`, or selecting/picking verified squad/duo members for `DUO`/`SQUAD`. Server rejects if player lacks verified Free Fire game profile (`VERIFIED`), fails roster size (`1/2/4`), or if any member is already registered in another team in the same Arena.
- [ ] **REG-02**: On Arena registration, entry fee (if `> 0`) deducts from the Captain/Player Wallet with idempotent key `ARENA_<aid8>_<uid8>`. Players can withdraw before `REGISTRATION_CLOSED` (unless locked after close) for an automatic refund (`ARENA_REFUND_<aid8>_<uid8>`).
- [ ] **REG-03**: Admins can view Arena registrations, close registration manually (auto-cancelling with refunds if `< minTeams`, unless admin overrides minTeams / confirms cancel), and lock Duo/Squad roster edits once closed.

### Mode Selection, Round Calculator & Shuffle Engine

- [ ] **CALC-01**: Admin selects `CLASH_SQUAD` or `FULL_MAP` ONLY after `REGISTRATION_CLOSED` via `POST /api/v1/arenas/{id}/select-mode`.
- [ ] **CALC-02**: Live Round Calculator (`GET /api/v1/arenas/{id}/preview`) computes lobbies per round (`ceil(N / lobby_size)`), matches per round (`floor(N / 2) + filler` in CS Point-based), simulated elimination rounds, and validation warnings (e.g., `N <= finalistCount`, lobby rebalance).
- [ ] **SHUF-01**: `generateRound` acquires a pessimistic DB lock on `arenas`, uses Fisher-Yates with a persisted cryptographic `SecureRandom` `shuffle_seed`, evaluates ~500 candidate plans using a persisted `met_before_snapshot` matrix and exposure tracking (`unpairedCount`, `fillerCount`, `challengeCount`), and supports optional strength-balanced snake-draft seeding in later Point-based rounds.
- [ ] **SHUF-02**: Full Map splits teams into balanced lobbies differing in size by at most 1 (never 1-team lobby; merges too-small lobbies).
- [ ] **SHUF-03**: Clash Squad pairs teams cleanly; for odd N in Point-based, rotates the unpaired team fairly and pairs it in a filler match against the already-paired team with lowest filler duties and fewest repeats (respecting `rest_gap_minutes`, `counts_for_team_id` = unpaired team only); for odd N in Elimination, pairs the unpaired team in a challenge match against a randomly chosen round winner (a team can be challenged winner at most once per arena, respecting `rest_gap_minutes`).

### Scoring, Verification, Standings & Elimination

- [ ] **SCORE-01**: Match results accept Clash Squad (`roundsWonA`, `roundsWonB`, `deciderWinnerTeamId` required when `4-4`, forfeit) and Full Map (`placement`, `kills`, forfeit). Scores use `DECIMAL(10,2)` (`BigDecimal`) from `scoring_config_json` defaults (CS: `2` Win / `0.5` loss >= 3 rounds / `0`; FM: placement table `12,9,8,7,6...` + `1/kill`).
- [ ] **SCORE-02**: Verification workflow (`submitResults` -> `verifyResults`) locks scores and recomputes `arena_standings` from verified results only (excluding filler team exhibition points). Supports dispute flagging/resolution, forfeit handling, and verified result editing (only when next round has not been generated; otherwise requires explicit `rollbackRound`).
- [ ] **ELIM-01**: In Elimination Arenas, `completeRound` evaluates `rules_json` (`top_n_per_lobby`, `top_n_by_kills_overall`, `winners_only` with `union` deduplication and tie-breakers: `totalPoints -> booyahs -> kills -> bestLastPlacement`), generates a survival proposal, and requires admin `confirmAdvancement` (with override support & mandatory audit reason) before marking non-advancing teams `ELIMINATED`.
- [ ] **ELIM-02**: End conditions: CS Elimination finishes when 1 Champion remains; Full Map Elimination plays the final championship lobby when survivors fit `<= lobbySize` and crowns Champion & ranked finalists; Point-based finishes after round M (`FULL_MAP` marks top `finalistCount` as `FINALIST` and others `COMPLETED`; `CLASH_SQUAD` finalizes standings as result).

### UI, Home Poster, Real-Time & Verification

- [ ] **UI-HOME-01**: Home page fetches published non-cancelled Arenas (`status != DRAFT && status != CANCELLED`). When 0 exist, Home displays **zero** Arena sections and preserves exact existing layout; when `>= 1` exists, displays a FIRE & SHADOW Arena Poster showcase banner **at the top of Home** with Admin's uploaded poster image, status, countdown, prize pool, and CTA to `/arenas/:id`.
- [ ] **UI-ADMIN-01**: `AdminDashboard.tsx` adds an `Arenas` tab (`MANAGE_TOURNAMENTS` / `ROLE_SUPER_ADMIN`) supporting Arena Create/Edit + Poster upload, Registrations + Close button, Mode Selection Wizard + Round Preview, Round Manager (lobby/match cards, filler/challenge badges, per-match Room ID/PWD, CS/FM result forms, verification queue, dispute/forfeit/rollback), Advancement Review + override reason, and Leaderboard + Audit Log.
- [ ] **UI-PLAYER-01**: Player routes `/arenas` and `/arenas/:id` provide Arena list/details, Solo one-tap / Duo-Squad team registration, My Match view (displaying Room ID & Password ONLY to that match's non-eliminated participants), Leaderboard (`Overall`, `Per Round`, `Remaining Teams`, finalist/champion badges), and `Eliminated in Round X` read-only state.
- [ ] **NOTIF-01**: STOMP WebSocket events (`/topic/arenas`, `/topic/user/{email}/notifications`) and persistent DB notifications trigger on registration, round published, room details updated, match starting, advanced, eliminated, and finalist/champion.
- [ ] **TEST-01**: JUnit unit & simulation tests pass for scoring (`5-3`, `3-5 -> 0.5`, `2-6 -> 0`, `4-4 decider`), Full Map placement+kill math, elimination combinations/tie-breakers, seeded Fisher-Yates simulation (`7, 13, 25, 37, 50, 100` teams in CS & FM, Point & Elimination), room credential authorization, and concurrency locking; frontend lint + Vite build + existing app flows pass without regressions.

## Traceability

| Requirement | Phase | Status |
|-------------|-------|--------|
| ARENA-01, ARENA-02, ARENA-03, ARENA-04 | Phase 1 | Pending |
| REG-01, REG-02, REG-03 | Phase 1 | Pending |
| CALC-01, CALC-02, SHUF-01, SHUF-02, SHUF-03 | Phase 2 | Pending |
| SCORE-01, SCORE-02, ELIM-01, ELIM-02 | Phase 3 | Pending |
| UI-ADMIN-01 | Phase 4 | Pending |
| UI-HOME-01, UI-PLAYER-01, NOTIF-01, TEST-01 | Phase 5 | Pending |

**Coverage:**
- v1 requirements: 20 total
- Mapped to phases: 20
- Unmapped: 0

---
*Requirements defined: 2026-12-18*
*Last updated: 2026-12-18 after user confirmation of open items*
