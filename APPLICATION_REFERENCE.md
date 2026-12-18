# Esports Arena — Exhaustive Application Blueprint (Functions, Sections, APIs, State & Data)

> **Purpose:** Complete surgical reference map of the entire Esports Arena platform (`d:/project/gamebuild`). Consult this file before modifying any UI section, API endpoint, database table, or business rule so you can jump directly to the exact file, line range, state hook, DTO field, and coupled side effect without re-scanning the repository.  
> **Rule When Editing:** Do **NOT** break existing functionality. Always check coupled events (`CustomEvent`, STOMP topics, `localStorage`, `history.pushState`, permission checks, idempotent `paymentReference` keys) listed alongside each section below.

---

## Quick Navigation Index

1. [Where-to-Edit Cheat Sheet](#1-where-to-edit-cheat-sheet)
2. [Runtime Config, Build & Styling System](#2-runtime-config-build--styling-system)
3. [Database Schema (`V1`–`V20`), Entities & Repositories](#3-database-schema-v1v20-entities--repositories)
4. [Backend DTOs (Exact Request/Response Contracts)](#4-backend-dtos-exact-requestresponse-contracts)
5. [Backend Security, Filters & Exception Handling](#5-backend-security-filters--exception-handling)
6. [Backend Controllers & Service Implementations (With Line Ranges)](#6-backend-controllers--service-implementations-with-line-ranges)
7. [Real-Time WebSockets, PWA, Notifications & Client State Bus](#7-real-time-websockets-pwa-notifications--client-state-bus)
8. [Frontend Services & Shared Components (With Line Ranges)](#8-frontend-services--shared-components-with-line-ranges)
9. [Frontend Pages, Hooks, Handlers & UI Sections (With Line Ranges)](#9-frontend-pages-hooks-handlers--ui-sections-with-line-ranges)
10. [Critical Invariants & Known Quirk Register](#10-critical-invariants--known-quirk-register)

---

## 1. Where-to-Edit Cheat Sheet

| Feature / Area to Modify | Primary Frontend Target(s) | Primary Backend Target(s) | Coupled Side Effects / Events |
| :--- | :--- | :--- | :--- |
| **Navbar / Profile / Notification Bell / Mobile Drawer** | `App.tsx` (L204–448), `sw.js`, `notificationSoundService.ts` | `NotificationController.java`, `NotificationServiceImpl.java` | `navModalPushedRef` back stack (`App.tsx:L79-102`), `notificationsUpdated`, `walletUpdated`, click-outside `notificationsRef`/`profileRef` |
| **Theme Colors / Buttons / Glass Panels / Inputs** | `tailwind.config.js`, `index.css` (L1–65), `manifest.json`, `index.html` | HTML emails in `MailServiceImpl.java` & HTML response in `AuthController.java` | Keep Tailwind semantic names (`primary`, `secondary`, `gold`, `card`, `elevated`, `inputBg`, `borderColor`) |
| **Login / Register / OTP / Password Reset** | `Login.tsx`, `Signup.tsx`, `ForgotPassword.tsx`, `authService.ts` | `AuthController.java`, `AuthServiceImpl.java`, `MailServiceImpl.java`, `OtpVerification.java` | Cold-start retry (`api.ts:L95-121`), `@test.com` OTP bypass, initial `GameProfileRequest` submission on signup |
| **Profile Avatar & In-Game Credential Verification** | `EditProfile.tsx`, `AdminDashboard.tsx` (`game-verifications` tab) | `UserController.java`, `GameProfileVerificationController.java`, `UserServiceImpl.java`, `GameProfileVerificationServiceImpl.java`, `FileUploadService.java` | Credentials stay in `game_profile_requests` until approved (`gameProfileStatus`: `NONE`/`PENDING`/`VERIFIED`/`REJECTED`); Base64 `LONGTEXT` storage |
| **Home Page Mode Cards & Upcoming Preview** | `Home.tsx` (`L37–206` logged in, `L208–271` logged out) | `TournamentController.getAllTournaments` | Equal-height aligned cards (`h-[92px] sm:h-[104px]`), links to `/tournaments?mode=...` |
| **Tournaments Browse, Register, Room ID/PWD, Leaderboard** | `TournamentList.tsx`, `TournamentCard.tsx`, `ResultsModal.tsx`, `TeamMembersModal.tsx`, `tournamentService.ts` | `TournamentController.java`, `TournamentServiceImpl.java`, `TournamentRegistration.java` | Deducts entry fee from Captain wallet (`TOUR_*`), auto-creates Solo team, `tournamentsUpdated` + `walletUpdated`, `modalPushedRef` back stack |
| **Tournament Cancel / Delete / Team Removal Refunds** | `AdminDashboard.tsx` (`L783-897`), `TournamentList.tsx` (`L367-376`) | `TournamentServiceImpl.java` (`cancelTournament` L367, `deleteTournament` L402, `removeTeamFromTournament` L418, `refundAllRegisteredTeams` L680) | Idempotent key `REFUND_<tid8>_<teamid8>`, refunds Captain only, deletes registrations, notifies Captain |
| **Teams & Invite Codes** | `CreateTeam.tsx`, `TeamDetails.tsx`, `teamService.ts` | `TeamController.java`, `TeamServiceImpl.java` | Enforces max team size by registered mode (`1`/`2`/`4`), blocks `deleteTeam` if registered |
| **Wallet, Manual UPI QR Deposits, Withdrawals, Razorpay** | `WalletDashboard.tsx`, `walletService.ts` | `WalletController.java`, `WalletServiceImpl.java`, `SystemSettingController.java`, `SystemSettingServiceImpl.java` | Withdrawals lock funds upfront & refund on reject; deposits credit only on approve; `walletUpdated` + `adminUpdated` |
| **Admin Dashboard (8 Tabs, Stats, Polling, 10 Modals)** | `AdminDashboard.tsx` (L1–3170), `AdminTournamentCreate.tsx` | `UserController`, `TournamentController`, `WalletController`, `SupportController`, `GameProfileVerificationController`, `SystemSettingController` | `lastCountsRef` sound alerts (`L448-488`), 12s polling (`L435`), `adminModalPushedRef` back stack (`L271-321`), `?tab=` URL sync |
| **Support Tickets & Replies** | `Support.tsx`, `AdminDashboard.tsx` (`support` tab), `supportService.ts` | `SupportController.java`, `SupportServiceImpl.java` | `supportUpdated` + `adminUpdated` (`SUPPORT_TICKET_CREATED` / `REPLIED`) |
| **Live Match & Tournament Chat** | `LiveMatch.tsx`, `websocketService.ts` | `ChatController.java`, `MatchController.java`, `MatchServiceImpl.java` | Participant check via `/registered-teams`; STOMP SockJS `/ws` -> `/app/chat/{id}` & `/topic/tournament/{id}` |
| **Super Admin Bootstrap & Role/Permission Control** | `MakeSuperAdminPage.tsx`, `AdminDashboard.tsx` (`access-control` tab) | `RootSuperAdminController.java`, `AuthController.java`, `AdminTestController.java`, `UserServiceImpl.java` | Owner email approval link (`pendingUrlSuperAdminRequests`) & 2s polling `/auth/super-admin-status` |

---

## 2. Runtime Config, Build & Styling System

### Backend Configuration
* **`backend/pom.xml`**: Spring Boot `3.3.0`, Java `17`, Lombok, MapStruct `1.5.5.Final`, `jjwt` (`0.12.5`), `razorpay-java` (`1.4.3`), `spring-boot-starter-{data-jpa,mail,security,validation,web,websocket}`, `flyway-core` + `flyway-mysql`, `mysql-connector-j`.
* **`backend/src/main/java/com/esports/Application.java`** (`14 lines`): `@SpringBootApplication`, `@EnableScheduling`.
* **`backend/src/main/resources/application.yml`** (`79 lines`):
  * Lazy bean init (`spring.main.lazy-initialization: true`) & deferred JPA bootstrap (`bootstrap-mode: deferred`).
  * Multipart limit: `max-file-size: 15MB`, `max-request-size: 15MB`.
  * SMTP fallback: `smtp.gmail.com:587` (`SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `3000ms` timeouts) + Brevo HTTP key `app.brevo.api-key` (`BREVO_API_KEY`).
  * Datasource: MySQL driver (`com.mysql.cj.jdbc.Driver`), TiDB default URL (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`), Hikari pool (`max: 5`, `minIdle: 1`, `initialization-fail-timeout: 0`).
  * JPA: `open-in-view: false`, `hibernate.ddl-auto: none`, `preferred_uuid_jdbc_type: VARCHAR`.
  * Flyway: `enabled: true`, `locations: classpath:db/migration`, `baseline-on-migrate: true`, `repair-on-migrate: true`. (`FlywayConfig.java` L11 runs `flyway.repair()` before `flyway.migrate()`).
  * App props: `server.port: ${PORT:8080}`, `app.jwt.secret`, `app.jwt.expiration: 86400000` (24h), `app.razorpay.{key-id,key-secret}`, `app.frontend-url`.
* **`Dockerfile`**: Multi-stage build compiling `backend/` with `maven:3.9.6-eclipse-temurin-17` and running `app.jar` on `eclipse-temurin:17-jre` exposing `8080`.

### Frontend Configuration & Design System
* **`frontend/package.json`**: React `19.2.7`, `react-router-dom 7.18.0`, `axios 1.18.1`, `framer-motion 12.42.0`, `lucide-react 1.21.0`, `@stomp/stompjs 7.3.0`, `sockjs-client 1.6.1`, `tailwindcss 3.4.19`, TypeScript `6.0.2`, Vite `8.1.0`, `oxlint 1.69.0`.
* **`frontend/tailwind.config.js`** (`82 lines`):
  * Colors: `background` (`#0B0B0F`), `secondaryBg` (`#111116`), `surface` / `card` (`#17171F`), `surfaceHighlight` / `elevated` (`#20202A`), `inputBg` (`#14141B`), `borderColor` / `borderDark` (`#303039`), `primary` (`#FF5A1F`, hover `#FF733B`, dark `#E0450F`, light `#FF8854`), `secondary` (`#FF2020`, hover `#FF4747`, dark `#D81212`, light `#FF6B6B`), `gold` (`#FFD700`, hover `#FFE033`, dark `#E6C200`, light `#FFF080`), `accent` (`#FF5A1F`), `textPrimary` (`#FFFFFF`), `textSecondary` (`#A1A1AA`).
  * Shadows: `fire-sm/md/lg`, `red-sm`, `gold-sm`, `card-dark`. Animations: `fade-in`, `pulse-glow`. Fonts: `sans: Inter`, `display: Outfit`.
* **`frontend/src/index.css`** (`65 lines`):
  * Body base: `#0B0B0F` background, `#FFFFFF` text, Fire & Shadow scrollbar (`#0B0B0F` track, `#303039` thumb, `#FF5A1F` hover).
  * Component utility classes (`@layer components`): `.glass-panel` (L34), `.elevated-panel` (L38), `.input-field` (L42), `.btn-primary` (L46), `.btn-secondary` (L50), `.badge-live` (L54), `.badge-gold` (L58), `.custom-scrollbar` / `.hide-scrollbar` utilities.
* **`vercel.json`**: Builds `frontend/dist` and rewrites all routes to `/index.html`.

---

## 3. Database Schema (`V1`–`V20`), Entities & Repositories

All Flyway scripts live in `backend/src/main/resources/db/migration/`:

| Migration | Schema Changes |
| :--- | :--- |
| `V1__init_schema.sql` | Creates `roles`, `users`, `wallets`. Seeds `ROLE_SUPER_ADMIN`, `ROLE_ADMIN`, `ROLE_MODERATOR`, `ROLE_ORGANIZER`, `ROLE_TEAM_CAPTAIN`, `ROLE_PLAYER`, `ROLE_GUEST`. |
| `V2__esports_modules_schema.sql` | Creates `teams`, `team_members` (`PRIMARY KEY (team_id, user_id)`), `tournaments`. |
| `V3__matches_schema.sql` | Creates `matches`, `match_results` (`PRIMARY KEY (match_id, team_id)`), `chat_messages`. |
| `V4__wallet_transactions_schema.sql` | Creates `transactions`. |
| `V5__add_invite_code_to_teams.sql` | Adds `teams.invite_code VARCHAR(10)` + unique index `idx_teams_invite_code`. |
| `V6__tournament_registrations_schema.sql` | Creates `tournament_registrations` with unique `uk_tourn_reg_team (tournament_id, team_id)`. |
| `V7__tournament_prize_distribution.sql` | Adds `per_kill_prize`, `first_prize`, `second_prize`, `third_prize` (`DECIMAL(10,2)`) to `tournaments`. |
| `V8__add_registration_closing_time.sql` | Adds `tournaments.registration_closing_time DATETIME(6)`. |
| `V9__add_slot_number.sql` | Adds `tournament_registrations.slot_number INT`. |
| `V10__add_placement_and_kills_to_registrations.sql` | Adds `placement INT`, `kills INT DEFAULT 0` to `tournament_registrations`. |
| `V11__add_last_active_at_to_users.sql` | Adds `users.last_active_at DATETIME NULL`. |
| `V12__add_is_blocked_to_users.sql` | Adds `users.is_blocked BOOLEAN NOT NULL DEFAULT FALSE`. |
| `V13__create_otp_verifications.sql` | Creates `otp_verifications` (`email UNIQUE`, `otp VARCHAR(6)`, `expires_at TIMESTAMP`). |
| `V14__support_and_notifications.sql` | Creates `support_tickets` (`status` default `'Pending'`), `notifications` (`is_read` default `FALSE`). |
| `V15__system_settings_and_admin_permissions.sql` | Creates `system_settings` (`setting_key PK`, `setting_value`), seeds `upi_id` (`ultimatebackup112-1@okaxis`) & `upi_qr_url` (`''`), adds `users.permissions TEXT NULL`. |
| `V16__increase_avatar_url_size.sql` | Alters `users.avatar_url` to `LONGTEXT`. |
| `V17__increase_system_setting_value_size.sql` | Alters `system_settings.setting_value` to `LONGTEXT`. |
| `V18__add_room_credentials_to_tournaments.sql` | Adds `tournaments.room_id VARCHAR(100)` & `room_password VARCHAR(100)`. |
| `V19__add_min_level_and_game_level.sql` | Adds `users.game_level INT DEFAULT 1` & `tournaments.min_level INT DEFAULT 1`. |
| `V20__create_game_profile_requests.sql` | Adds `users.game_profile_status VARCHAR(50) DEFAULT 'VERIFIED'` & creates `game_profile_requests` (`ON DELETE CASCADE` FK to `users`). |
| `V21__create_arena_schema.sql` | Creates the 9 isolated Arena tables (`arenas`, `arena_teams`, `arena_team_members`, `arena_rounds`, `arena_matches`, `arena_match_participants`, `arena_match_results`, `arena_standings`, `arena_audit_log`). |

### JPA Entities & Repository Query Methods

1. **`BaseEntity`** (`entity/BaseEntity.java`, 34L): `id` (`UUID`, `VARCHAR(36)`), `createdAt`, `updatedAt`, `isDeleted` (`false`). Inherited by all entities except `TeamMember`, `MatchResult`, `SystemSetting`.
2. **`Role`** (`entity/Role.java`, 17L) -> `RoleRepository`: `findByName(String)`. Field: `name`.
3. **`User`** (`entity/User.java`, 64L) -> `UserRepository`: `findByEmail(String)` (`@EntityGraph(attributePaths={"role"})`), `existsByEmail(String)`.
   * Fields: `email`, `passwordHash`, `role` (`EAGER`), `freeFireUid`, `gameName`, `gameLevel` (`1`), `gameProfileStatus` (`"VERIFIED"` entity default; set to `"PENDING"`/`"NONE"` in registration), `avatarUrl`, `lastActiveAt`, `isBlocked` (`false`), `permissions` (`TEXT`).
   * Method L52: `hasPermission(String requiredPermission)` — returns `true` for `ROLE_SUPER_ADMIN`, `false` for non-`ROLE_ADMIN` or null/empty `permissions`, else splits CSV on `,` with trimming.
4. **`Wallet`** (`entity/Wallet.java`, 25L) -> `WalletRepository`: `findByUserId(UUID)`. Fields: `user`, `balance`.
5. **`Transaction`** (`entity/Transaction.java`, 34L) -> `TransactionRepository`: `findByWalletIdOrderByCreatedAtDesc(UUID)`, `findByTransactionTypeAndStatusOrderByCreatedAtDesc(TransactionType, TransactionStatus)`, `existsByPaymentReference(String)`, `findByPaymentReference(String)`.
   * Enums: `TransactionType` (`DEPOSIT`, `WITHDRAWAL`, `TOURNAMENT_FEE`, `PRIZE`), `TransactionStatus` (`PENDING`, `SUCCESS`, `FAILED`).
   * Fields: `wallet`, `amount`, `transactionType`, `status`, `paymentReference`, `description`.
6. **`Team`** (`entity/Team.java`, 25L) -> `TeamRepository`: `findByCaptain(User)`, `findByInviteCode(String)`. Fields: `name`, `logoUrl`, `captain`, `inviteCode`.
7. **`TeamMember`** (`entity/TeamMember.java`, 44L) -> `TeamMemberRepository`: `findByTeam_Id(UUID)`, `findByUser_Id(UUID)`, `findByTeam_IdAndUser_Id(UUID, UUID)`, `deleteByTeam_Id(UUID)`.
   * Fields: `@EmbeddedId id (teamId, userId)`, `team`, `user`, `memberRole`, `joinedAt`.
8. **`Tournament`** (`entity/Tournament.java`, 66L) -> `TournamentRepository`: `findTournamentsByUserEmail(String)` (joins `TournamentRegistration` & `TeamMember` where `t.isDeleted = false`), `findTournamentsByUserId(UUID)`.
   * Fields: `name`, `description`, `entryFee`, `prizePool`, `perKillPrize`, `firstPrize`, `secondPrize`, `thirdPrize`, `status` (`"Upcoming"`), `gameMap`, `gameMode`, `matchTiming`, `registrationClosingTime`, `organizer`, `roomId`, `roomPassword`, `minLevel` (`1`).
9. **`TournamentRegistration`** (`entity/TournamentRegistration.java`, 38L) -> `TournamentRegistrationRepository`: `findByTournament_Id`, `findByTeam_Id`, `findByTournament_IdAndTeam_Id`, `existsByTournament_IdAndTeam_Id`, `countByTournament_Id`.
   * Fields: `tournament`, `team`, `registeredAt`, `slotNumber`, `placement`, `kills` (`0`), `status` (`"REGISTERED"`).
10. **`GameProfileRequest`** (`entity/GameProfileRequest.java`, 36L) -> `GameProfileRequestRepository`: `findByStatusOrderByCreatedAtAsc(String)`, `findByUserOrderByCreatedAtDesc(User)`, `findFirstByUserAndStatusOrderByCreatedAtDesc(User, String)`.
    * Fields: `user` (`EAGER`), `gameName`, `freeFireUid`, `gameLevel`, `status` (`"PENDING"`), `rejectionReason`.
11. **`SupportTicket`** (`entity/SupportTicket.java`, 30L) -> `SupportTicketRepository`: `findByUser_EmailOrderByCreatedAtDesc`, `findAllByOrderByCreatedAtDesc`. Fields: `user`, `subject`, `message`, `status` (`"Pending"`), `reply`.
12. **`Notification`** (`entity/Notification.java`, 27L) -> `NotificationRepository`: `findByUser_EmailOrderByCreatedAtDesc`, `@Modifying markAllAsReadForUser`. Fields: `user` (`@JsonIgnore`), `title`, `message`, `isRead`.
13. **`OtpVerification`** (`entity/OtpVerification.java`, 24L) -> `OtpVerificationRepository`: `findByEmail`. Fields: `email`, `otp`, `expiresAt`.
14. **`SystemSetting`** (`entity/SystemSetting.java`, 33L) -> `SystemSettingRepository`: `findBySettingKey`. Fields: `settingKey` (PK), `settingValue`, `updatedAt`.
15. **`Match`** (`entity/Match.java`, 29L) -> `MatchRepository`: `findByTournamentId`. Fields: `tournament`, `roomId`, `roomPassword`, `status` (`"Pending"`), `startTime`.
16. **`MatchResult`** (`entity/MatchResult.java`, 43L): `id (matchId, teamId)`, `match`, `team`, `killPoints`, `placementPoints`, `totalPoints`.
17. **`ChatMessage`** (`entity/ChatMessage.java`, 23L) -> `ChatMessageRepository`: `findByTournamentIdOrderByCreatedAtAsc`, `deleteByUserId`. Fields: `tournament`, `user`, `content`.

---

## 4. Backend DTOs (Exact Request/Response Contracts)

Located in `backend/src/main/java/com/esports/dto/`:

* **`AuthRequest`**: `email`, `password`
* **`RegisterRequest`**: `email`, `password`, `gameName`, `freeFireUid`, `gameLevel` (`Integer`), `otp`
* **`ResetPasswordRequest`**: `email`, `otp`, `newPassword`
* **`AuthResponse`**: `token`, `id` (`UUID`), `email`, `role`, `gameName`, `freeFireUid`, `gameLevel`, `gameProfileStatus`, `avatarUrl`, `permissions`
* **`UserDto`**: `id`, `email`, `role`, `gameName`, `freeFireUid`, `gameLevel`, `gameProfileStatus`, `avatarUrl`, `createdAt`, `lastActiveAt`, `isBlocked`, `permissions`
* **`UpdateAdminRoleRequest`**: `role`, `permissions`
* **`UpdateUserRoleResponseDto`**: `requiresConfirmation` (`boolean`), `message`, `user` (`UserDto`)
* **`ConfirmSuperAdminRequest`**: `confirmationCode`
* **`GameProfileRequestDto`**: `id`, `userId`, `userEmail`, `userAvatarUrl`, `currentGameName`, `currentFreeFireUid`, `currentGameLevel`, `requestedGameName`, `requestedFreeFireUid`, `requestedGameLevel`, `status`, `rejectionReason`, `createdAt`, `updatedAt`
* **`TeamDto`**: `id`, `name`, `logoUrl`, `captainId`, `inviteCode`, `captainFreeFireUid`
* **`TeamMemberDto`**: `userId`, `gameName`, `freeFireUid`, `avatarUrl`, `memberRole`, `joinedAt`
* **`TournamentDto`**: `id`, `name`, `description`, `entryFee`, `prizePool`, `perKillPrize`, `firstPrize`, `secondPrize`, `thirdPrize`, `status`, `gameMap`, `gameMode`, `matchTiming`, `registrationClosingTime`, `registeredCount`, `maxCapacity`, `updatedAt`, `roomId`, `roomPassword`, `minLevel`, `registeredTeamId`, `registeredTeamName`, `registeredTeamInviteCode`
* **`TournamentRegistrationDto`**: `id`, `tournamentId`, `teamId`, `teamName`, `teamLogoUrl`, `captainEmail`, `captainGameName`, `captainFreeFireUid`, `members` (`List<TeamMemberDto>`), `registeredAt`, `slotNumber`, `placement`, `kills`, `status`
* **`TournamentResultUpdateDto`**: `firstPlaceTeamId`, `secondPlaceTeamId`, `thirdPlaceTeamId`, `teamKills` (`Map<UUID, Integer>`)
* **`RoomUpdateDto`**: `roomId`, `roomPassword`
* **`RoomCredentialsDto`**: `roomId`, `roomPassword`, `isUpdated` (`@JsonProperty("isUpdated")` `boolean`), `message`
* **`WalletDto`**: `id`, `balance`
* **`DepositRequest`**: `amount` (`BigDecimal`), `paymentReference` (`String`)
* **`WithdrawRequest`**: `amount` (`BigDecimal`), `method` (`"UPI"` | `"BANK"`), `upiId`, `accountNumber`, `accountHolderName`, `ifscCode`
* **`TransactionDto`**: `id`, `amount`, `transactionType`, `status`, `description`, `paymentReference`, `userEmail`, `username`, `createdAt`
* **`PaymentSettingsDto`**: `upiId`, `upiQrUrl`
* **`RazorpayOrderResponse`**: `orderId`, `amount`, `currency`, `receipt`
* **`RazorpayPaymentVerificationDto`**: `razorpayOrderId`, `razorpayPaymentId`, `razorpaySignature`, `amount`
* **`SupportTicketRequest`**: `subject`, `message`
* **`SupportTicketReplyRequest`**: `reply`
* **`SupportTicketDto`**: `id`, `userEmail`, `user` (`UserSummary { email, gameName }`), `subject`, `message`, `status`, `reply`, `createdAt`
* **`MatchDto`**: `id`, `tournamentId`, `roomId`, `roomPassword`, `status`, `startTime`
* **`ChatMessageDto`**: `id`, `tournamentId`, `senderName`, `content`, `timestamp`
* **`RealtimeEventDto`**: `type`, `message`, `data`

---

## 5. Backend Security, Filters & Exception Handling

* **`SecurityConfig`** (`config/SecurityConfig.java`, 94L):
  * L38–60: Stateless JWT filter before `UsernamePasswordAuthenticationFilter`; permits `OPTIONS /**`, `/`, `/ping`, `/health`, `/api/v1/auth/**`, `/api/v1/public/**`, `/api/v1/test/**`, `/request-super-admin/**`, `/make-super-admin/**`, `/make-super-admin-direct/**`, `GET /api/v1/tournaments/**`, `/uploads/**`, `/ws/**`, `/error`, `/favicon.ico`. All else authenticated.
  * L63–78: `DaoAuthenticationProvider` + `BCryptPasswordEncoder`.
  * L81–93: `corsConfigurationSource()` allowing `*` origin patterns with credentials (`maxAge 3600s`).
* **`WebMvcConfig`** (`config/WebMvcConfig.java`, 33L): CORS L15 + maps `/uploads/**` -> `file:<abs>/uploads/`.
* **`JwtAuthFilter`** (`filter/JwtAuthFilter.java`, 117L):
  * L36–87: Extracts `Bearer` JWT -> `jwtUtil.extractUsername` -> `CustomUserDetailsService.loadUserByUsername` (catches `UsernameNotFoundException` -> `401`). If locked (`isBlocked == true`), writes `403 {"message": "Your account has been blocked. Please contact customer support."}` and stops filter chain. If disabled (`isDeleted == true`), writes `401 {"message": "Your account has been deleted."}`. Validates token -> sets `SecurityContextHolder` -> calls `updateUserLastActive(userEmail)`.
  * L92–116: `updateUserLastActive` checks `ConcurrentHashMap lastActiveCache`; at most once every `300s` (5 mins) runs async update setting `user.setLastActiveAt(LocalDateTime.now())`.
* **`CustomUserDetailsService`** (`security/CustomUserDetailsService.java`, 35L): L21–34 maps `isDeleted` to `!enabled` and `isBlocked` to `!accountNonLocked`, grants single authority `user.getRole().getName()`.
* **`JwtUtil`** (`security/JwtUtil.java`, 84L): L28 `@PostConstruct init()` caches HMAC key; L64 `generateToken(username, role)` sets `role` claim and 24h expiration; L80 `validateToken`.
* **`GlobalExceptionHandler`** (`controller/GlobalExceptionHandler.java`, 94L): JSON `{ "error": ..., "message": ... }`:
  * `ResponseStatusException` (L19 -> original status), `AuthenticationException` (L27 -> 401), `AccessDeniedException` (L35 -> 403), `IllegalArgumentException` (L43 -> 400), `MissingServletRequestParameterException` (L51 -> 400), `NoResourceFoundException` (L59 -> 404), `HttpRequestMethodNotSupportedException` (L67 -> 405), `RuntimeException` (L75 -> 403 if message contains `"Unauthorized"`/`"Access Denied"`, else 400), `Exception` (L87 -> 500).

---

## 6. Backend Controllers & Service Implementations (With Line Ranges)

### Auth & Super Admin Bootstrap
* **`AuthController`** (`controller/AuthController.java`, 166L, `/api/v1/auth`):
  * `POST /register` (L18, `MULTIPART_FORM_DATA_VALUE`): accepts `email`, `password`, `otp`, `freeFireUid`, `gameName`, `gameLevel` or `game_level`, `avatar` -> `authService.register`.
  * `POST /send-otp?email=` (L46) -> `authService.sendOtp`.
  * `POST /login` (L52, `@RequestBody AuthRequest`) -> `authService.authenticate`.
  * `POST /forgot-password/send-otp?email=` (L57) -> `authService.sendForgotPasswordOtp`.
  * `POST /forgot-password/reset` (L63, `@RequestBody ResetPasswordRequest`) -> `authService.resetPassword`.
  * `GET /make-super-admin/**` (L69) -> `authService.makeSuperAdmin(email, baseUrl)`.
  * `GET /verify-super-admin`, `GET /confirm-super-admin-link?token=` (L104) -> returns HTML confirmation page (escaped via `HtmlUtils.htmlEscape`) redirecting to `${app.frontend-url}/admin/dashboard` after 3s.
  * `GET /super-admin-status?email=` (L156) -> `authService.checkSuperAdminStatus(email)` (`404` if null).
* **`RootSuperAdminController`** (`controller/RootSuperAdminController.java`, 55L): `GET /request-super-admin/**`, `/make-super-admin/**`, `/make-super-admin-direct/**` (L16) -> calls `makeSuperAdminDirect` if `direct=true` or URI has `"direct"`, else `makeSuperAdmin`.
* **`AdminTestController`** (`controller/AdminTestController.java`, 73L, `/api/v1/test`): `GET /make-admin` (L19, returns `403 DEACTIVATED`), `GET /make-super-admin/**` (L26), `GET /remove-admin/{email}` (L60, downgrades to `ROLE_PLAYER`).
* **`AuthServiceImpl`** (`serviceImpl/AuthServiceImpl.java`, 480L):
  * `register` (L46–160): Rejects non-`@gmail.com` unless `@test.com`. Validates OTP against `OtpVerification` (deletes on success). Password rules: `length > 8`, `[a-zA-Z]`, `[0-9]`, `[^a-zA-Z0-9]`. Saves avatar via `FileUploadService.saveAvatar`. Sets `gameProfileStatus` (`"PENDING"` if any game field passed, else `"NONE"`), calls `gameProfileVerificationService.submitRequest(...)` if `hasGameInfo`, creates `Wallet`, returns JWT `AuthResponse`.
  * `authenticate` (L163–197): AuthManager check -> blocks if `isBlocked` or `isDeleted` -> returns `AuthResponse`.
  * `sendOtp` (L201–230) & `sendForgotPasswordOtp` (L234–263): 6-digit `SecureRandom` OTP, 10m TTL, delegates to `MailService`.
  * `resetPassword` (L267–323): Verifies trimmed OTP (skipped `@test.com`), enforces password strength, encodes BCrypt hash.
  * `makeSuperAdmin` (L346–370): Stores 24h UUID token in static `pendingUrlSuperAdminRequests`, emails link via `mailService.sendSuperAdminConfirmationLink`; falls back to `makeSuperAdminDirect` on exception.
  * `makeSuperAdminDirect` (L374–406) & `confirmSuperAdminViaToken` (L410–453): Creates user (+ `Wallet`) or upgrades existing user to `ROLE_SUPER_ADMIN`.
  * `checkSuperAdminStatus` (L457–479): Generates fresh JWT & returns `AuthResponse` (including `gameProfileStatus`).
* **`MailServiceImpl`** (`serviceImpl/MailServiceImpl.java`, 324L):
  * Async (`CompletableFuture.runAsync`) HTML emails: `sendOtp` (L26), `sendSupportReport` (L74), `sendResetPasswordOtp` (L116), `sendSuperAdminPromotionConfirmation` (L160), `sendSuperAdminConfirmationLink` (L209).
  * Helper `sendViaBrevoHttpApi` (L268–323): HTTP `POST` (`URI.create(...).toURL()`) to `https://api.brevo.com/v3/smtp/email` with `api-key` header, `escapeJson` escaping, and null-guarded error stream; returns `false` if `BREVO_API_KEY` blank/fails, triggering `JavaMailSender` SMTP fallback.

### Users, File Uploads & Game Profile Verification
* **`UserController`** (`controller/UserController.java`, 104L, `/api/v1/users`):
  * `PUT|POST /profile` (L19) -> `userService.updateProfile` -> returns `AuthResponse`.
  * `GET /me` (L44) -> returns current user's `AuthResponse`.
  * `GET /` (L61) -> `getAllUsers`; `GET /admins` (L66) -> `getAllAdmins`.
  * `PUT /{userId}/role` (L71) -> `updateUserRoleAndPermissions`; `POST /{userId}/confirm-super-admin` (L79) -> `confirmSuperAdminPromotion`.
  * `PUT /{userId}/block` (L87) & `/unblock` (L93); `DELETE /{userId}` (L99).
* **`UserServiceImpl`** (`serviceImpl/UserServiceImpl.java`, 338L):
  * `updateProfile` (L46–71): Submits game info via `gameProfileVerificationService.submitRequest` (preserves old verified fields until approved); saves avatar Base64 URL.
  * `getAllUsers` (L75–82): Requires `MANAGE_USERS`. Filters `!isDeleted`.
  * `getAllAdmins` (L86–94): Requires `ROLE_SUPER_ADMIN`.
  * `updateUserRoleAndPermissions` (L98–128): SuperAdmin only; normalizes role name (`ROLE_` prefix) and trims `permissions` CSV.
  * `confirmSuperAdminPromotion` (L132–172): Verifies 6-digit code in `pendingSuperAdminPromotions`.
  * `blockUser` (L176–187) & `unblockUser` (L191–202): Sub-Admins blocked from touching Super Admins (`403`).
  * `deleteUser` (L206–290): Hard deletes in 10 native SQL steps across `notifications`, `game_profile_requests`, `support_tickets`, `otp_verifications`, `chat_messages`, `team_members`, captained teams (`match_results` -> `tournament_registrations` -> `team_members` -> `teams`), nulls `tournaments.organizer_id`, deletes `transactions` -> `wallets`, then `userRepository.delete(user)`.
* **`GameProfileVerificationController`** (`controller/GameProfileVerificationController.java`, 83L, `/api/v1`):
  * `POST /users/game-profile/submit` (L30, `SubmitProfileRequest { gameName, freeFireUid, gameLevel }`).
  * `GET /users/game-profile/my-request` (L42).
  * `GET /admin/game-profile-requests` (L49), `POST /admin/game-profile-requests/{id}/approve` (L56), `POST /admin/game-profile-requests/{id}/reject?reason=` (L66).
* **`GameProfileVerificationServiceImpl`** (`serviceImpl/GameProfileVerificationServiceImpl.java`, 185L):
  * `submitRequest` (L32–61): Reuses existing `PENDING` request if present, updates user `gameProfileStatus = "PENDING"`, publishes `ADMIN_UPDATE: GAME_PROFILE_REQUEST_SUBMITTED`.
  * `approveRequest` (L87–119): Copies `gameName`/`freeFireUid`/`gameLevel` onto `User`, sets `"VERIFIED"`, creates notification, emits `ADMIN_UPDATE: GAME_PROFILE_REQUEST_APPROVED` & `NOTIFICATION_UPDATE`.
  * `rejectRequest` (L123–151): Marks request `"REJECTED"`, sets `user.gameProfileStatus = "REJECTED"`, notifies user + admin.
  * `verifyAdmin` (L153–163): Verifies `ROLE_ADMIN`/`ROLE_SUPER_ADMIN`, checks `admin.hasPermission("MANAGE_USERS") || admin.hasPermission("MANAGE_GAME_VERIFICATIONS")`, throws `ResponseStatusException(403/401)`.
* **`FileUploadService`** (`service/FileUploadService.java`, 77L): `saveAvatar` (L17–45) & `saveQrCode` (L49–76) write to `uploads/{avatars,qr}/` best-effort AND return `data:<contentType>;base64,<data>` URLs for persistent DB storage.

### Tournaments, Registrations, Refunds & Teams
* **`TournamentController`** (`controller/TournamentController.java`, 209L, `/api/v1/tournaments`):
  * `POST /` (L21), `GET /` (L26)
  * `POST /{id}/register` (L31, `{ teamId }`), `POST /{id}/register-solo` (L45), `POST /{id}/join-via-invite` (L57, `{ inviteCode }` or `?inviteCode=`)
  * `GET /my-registered` (L78), `GET /user/{userId}/registered` (L87), `GET /{id}/registrations` (L98), `GET /{id}/registered-teams` (L109)
  * `PUT /{id}/cancel` (L120), `PUT /{id}/reschedule` (L131, `{ matchTiming }` ISO local datetime), `DELETE /{id}/registrations/{teamId}` (L144), `DELETE /{id}` (L157)
  * `PUT /{id}/result` (L169, `@RequestBody TournamentResultUpdateDto`), `GET /{id}/results` (L181)
  * `PUT /{id}/room-credentials` (L190, `@RequestBody RoomUpdateDto`), `GET /{id}/room-credentials` (L201)
* **`TournamentServiceImpl`** (`serviceImpl/TournamentServiceImpl.java`, 989L):
  * `createTournament` (L54–84): Calls `verifyAdmin(userEmail)`, saves tournament, defaults `minLevel = 1`, broadcasts `TOURNAMENT_UPDATE: TOURNAMENT_CREATED`.
  * `getAllTournaments` (L88–92): Filters `!isDeleted`, sets `registeredCount` & `maxCapacity` (`getMaxCapacityForMode` L640: Clash Squad=`2`, Solo=`50`, Duo=`25`, Squad=`12`, fallback=`999`).
  * `registerForTournament` (L96–206): Enforces `gameName`/`freeFireUid`/`gameLevel`, blocks `PENDING`/`REJECTED`/`NONE` profile status, rejects deleted/`Cancelled`/`Finished`, checks `captain.gameLevel >= minLevel` and every team member `gameLevel >= minLevel`, registration open, captain ownership, duplicate team or duplicate user-already-in-another-team check (returns existing reg if already registered), `assignSlotAndValidateCapacity` (L737–768 assigns lowest unused slot `1..maxTeams`), deducts `entryFee` (`TOURNAMENT_FEE`, ref `TOUR_<tid8>_TEAM_<teamid8>`), broadcasts `TOURNAMENT_REGISTERED` & `WALLET_UPDATE`.
  * `registerSoloForTournament` (L210–311): Enforces `gameName`/`freeFireUid`/`gameLevel`, verified profile, not deleted/`Cancelled`/`Finished`, `minLevel`, and `"Full Map - Solo"`; deducts `entryFee` (`TOUR_<tid8>_SOLO_<uid8>`), auto-creates `Team` `"<gameName> (Solo)"` + `TeamMember` (`"Captain"`), creates registration & slot.
  * `getRegistrationsForTournament` (L315–321): Enforces `verifyAdmin(userEmail)` (`MANAGE_TOURNAMENTS`).
  * `joinTournamentViaInvite` (L477–564): Joins team by uppercase `inviteCode`; validates `minLevel` and mode team size (`Solo=1`, `Duo=2`, `Squad`/`Clash Squad=4`).
  * `cancelTournament` (L367–381): Sets `"Cancelled"`, calls `refundAllRegisteredTeams`.
  * `deleteTournament` (L402–414): Unless `"Finished"`, calls `refundAllRegisteredTeams`; sets `isDeleted = true`.
  * `removeTeamFromTournament` (L418–473): If `entryFee > 0`, refunds captain idempotently with `REFUND_<tid8>_<teamid8>`, notifies captain, pushes wallet balance, deletes registration.
  * `refundAllRegisteredTeams` (L680–735): Loops registrations, credits captain idempotently (`REFUND_<tid8>_<teamid8>`), pushes live wallet & notification, deletes all registrations.
  * `updateTournamentResults` (L772–862): Sets `placement` (1/2/3) & null-safe `kills`; if `!alreadyFinished`, credits captain (`TransactionType.PRIZE`, idempotent ref `PRIZE_<tid8>_<teamid8>`) and pushes live `WALLET_UPDATE`; sets status `"Finished"`.
  * `getTournamentResults` (L866–884): Sorts placement asc then kills desc.
  * `updateRoomCredentials` (L924–951) & `getRoomCredentials` (L955–988): Saves room ID/pwd, pushes `/topic/tournaments/{id}/room` & notifies captains; `getRoomCredentials` allows admins or registered participants (`findTournamentsByUserEmail`).
* **`TeamController`** (`controller/TeamController.java`, 66L, `/api/v1/teams`): `POST /` (L19), `POST /join` (L24, wraps errors as `{success:false, message}` `200 OK`), `GET /` (L39), `GET /my-teams` (L44), `GET /{teamId}/members` (L49), `DELETE /{teamId}/members/{userId}` (L54), `DELETE /{teamId}` (L61).
* **`TeamServiceImpl`** (`serviceImpl/TeamServiceImpl.java`, 262L):
  * `createTeam` (L31–73): `@Transactional`, requires IGN + UID & non-blank trimmed team name, sets 6-char uppercase UUID inviteCode, adds captain (`"Captain"`).
  * `joinTeam` (L77–165): `@Transactional`, normalizes `inviteCode.trim().toUpperCase()`, requires IGN + UID, computes tightest capacity (`1`/`2`/`4`) across any existing registrations for that team, adds `"Player"`.
  * `removeMember` (L217–239): `@Transactional`, captain or self only; blocks captain removal.
  * `deleteTeam` (L243–261): Captain only; throws if team is in any `TournamentRegistration`.

### Wallet, Payments, Support, Notifications, Settings & Matches
* **`WalletController`** (`controller/WalletController.java`, 115L, `/api/v1/wallet`):
  * `GET /` (L22), `GET /transactions` (L28), `POST /deposit` (L34), `POST /razorpay-order` (L42), `POST /verify-payment` (L54), `POST /withdraw` (L62).
  * Admin: `GET /user/{userId}/transactions` (L70), `GET /user/{userId}/balance` (L78), `GET /admin/pending-deposits` (L86), `PUT /admin/verify-deposit/{txId}?approve=` (L92), `GET /admin/pending-withdrawals` (L101), `PUT /admin/verify-withdrawal/{txId}?approve=` (L107).
* **`WalletServiceImpl`** (`serviceImpl/WalletServiceImpl.java`, 510L):
  * `getWalletBalance` (L54), `getTransactionHistory` (L65), `getUserTransactionHistory` (L175), `getUserWalletBalance` (L195): Non-readonly `@Transactional` (safely supports `getOrCreateWallet`).
  * `depositFunds` (L79–113): Stores `DEPOSIT` + `PENDING` with `paymentReference` (UTR), does **not** credit balance yet, broadcasts `WALLET_UPDATE` & `ADMIN_UPDATE: DEPOSIT_REQUESTED`.
  * `withdrawFunds` (L117–172): Locks amount immediately by subtracting from `wallet.balance`; validates `UPI`/`BANK` required fields and records formatted description; broadcasts `WALLET_UPDATE` & `ADMIN_UPDATE: WITHDRAWAL_REQUESTED`.
  * `approveManualDeposit` (L342–407): Requires `MANAGE_DEPOSITS`. Checks `PENDING`. On approve: sets `SUCCESS` & credits balance. On reject: sets `FAILED`. Creates notification (safe `HALF_UP` scale formatting) + broadcasts `WALLET_UPDATE` & `ADMIN_UPDATE: DEPOSIT_PROCESSED`.
  * `approveWithdrawal` (L430–495): Requires `MANAGE_WITHDRAWALS`. Checks `PENDING`. On approve: marks `SUCCESS`. On reject: marks `FAILED` & refunds `transaction.getAmount()` back to `wallet.balance`. Creates notification + broadcasts `WALLET_UPDATE` & `ADMIN_UPDATE: WITHDRAWAL_PROCESSED`.
  * `createRazorpayOrder` (L236–260) & `verifyRazorpayPayment` (L264–299): Uses `RazorpayConfig` + `verifySignature` (`HmacSHA256`, L301–319).
* **`SupportController` / `SupportServiceImpl`** (68L / 140L, `/api/v1/support`): `POST /tickets`, `GET /tickets`, `GET /admin/tickets`, `POST /admin/tickets/{id}/reply` (`MANAGE_SUPPORT`). Resolving sends DB notification + `SUPPORT_UPDATE` + `ADMIN_UPDATE`.
* **`NotificationController` / `NotificationServiceImpl`** (37L / 61L, `/api/v1/notifications`): `GET /`, `PUT /{id}/read`, `PUT /read-all`. `createNotification` pushes to `/topic/user/{email}/notifications`.
* **`SystemSettingController` / `SystemSettingServiceImpl`** (32L / 71L, `/api/v1`): `GET /public/settings/payment` (returns `upiId` & `upiQrUrl`), `POST /admin/settings/payment` (`ROLE_SUPER_ADMIN` only, saves QR as Base64 via `FileUploadService.saveQrCode`).
* **`MatchController` / `MatchServiceImpl`** (28L / 56L, `/api/v1/matches`): `POST /`, `GET /tournament/{tournamentId}`.
* **`ChatController`** (`controller/ChatController.java`, 22L): `@MessageMapping("/chat/{tournamentId}")` -> `@SendTo("/topic/tournament/{tournamentId}")`.
* **`PublicController` & `FaviconController`**: `GET /, /ping, /api/v1/public/ping` -> `"pong"`; `GET /health, /api/v1/public/health` -> `{"status":"UP"}`; `GET /favicon.ico` -> `204`.

---

## 7. Real-Time WebSockets, PWA, Notifications & Client State Bus

### Backend -> Frontend STOMP Mapping (`RealtimeEventPublisher.java` <-> `websocketService.ts`)

| Topic | Backend Publisher (`RealtimeEventPublisher.java`) | Frontend Handler (`websocketService.ts`) | Window `CustomEvent` + Browser/Sound Action |
| :--- | :--- | :--- | :--- |
| `/topic/tournaments` | `publishTournamentUpdate` (L61) | L42–57 | `tournamentsUpdated`; if `type === 'ROOM_CREDENTIALS_UPDATE'`, `sendAppNotification('Match Room Details Updated! 🎮')` |
| `/topic/tournaments/{id}/room` | `publishRoomCredentialsUpdate` (L74) | Also sent to `/topic/tournaments` | Triggers room notification via global topic |
| `/topic/user/{email}/wallet` | `publishUserWalletUpdate` (L16) | L63–78 | `walletUpdated`; if `message !== 'Wallet balance updated'`, `sendAppNotification('Wallet Update 💳')` |
| `/topic/user/{email}/notifications` | `publishUserNotification` (L31) | L80–95 | `notificationsUpdated`; `sendAppNotification(notifTitle)` |
| `/topic/user/{email}/support` | `publishUserSupportUpdate` (L46) | L97–110 | `supportUpdated`; `sendAppNotification('Support Ticket Update 💬')` |
| `/topic/admin/updates` | `publishAdminUpdate` (L91) | L118–154 (if `ROLE_ADMIN`/`ROLE_SUPER_ADMIN`) | `adminUpdated`; fires native alert for `DEPOSIT_REQUESTED`, `WITHDRAWAL_REQUESTED`, `SUPPORT_TICKET_CREATED`, `GAME_PROFILE_REQUEST_SUBMITTED` |

### PWA Service Worker & Sound Pipeline
* **`main.tsx`** (L6–12): Registers `/sw.js` on load.
* **`public/sw.js`** (`30 lines`): `install` (`skipWaiting`), `activate` (`clients.claim`), `notificationclick` closes banner & navigates/focuses window to `event.notification.data.url`.
* **`services/notificationSoundService.ts`** (`146 lines`):
  * `playNotificationSound()` (L27–69): Plays 4-oscillator Web Audio sine chime (`659.25Hz`, `830.61Hz`, `987.77Hz`, `1318.51Hz`), falling back to `new Audio('/notification.wav')`.
  * `requestNotificationPermission()` (L74–90): Requests `Notification.requestPermission()`.
  * `sendAppNotification(title, options)` (L95–146): Calls `playNotificationSound()`, then displays via `navigator.serviceWorker.ready.showNotification` (with `/logo192.png` & vibration `[200,100,200]`) or falls back to `new Notification(...)`.

### `localStorage` & Custom Browser Events Map
* **`localStorage` keys**: `'token'` (JWT string), `'user'` (serialized `AuthResponse` JSON), `'userBlocked'` (`'true'` when blocked `403` detected).
* **Custom `window` events**: `'walletUpdated'`, `'tournamentsUpdated'`, `'notificationsUpdated'`, `'supportUpdated'`, `'adminUpdated'`, `'userBlocked'`, `'userUnblocked'`.

---

## 8. Frontend Services & Shared Components (With Line Ranges)

### Service Layer (`frontend/src/services/`)
* **`api.ts`** (`128 lines`):
  * `getApiBaseUrl` (L3): `VITE_API_BASE_URL` or `'http://localhost:8080/api/v1'`. Exports `API_BASE_URL`, `BACKEND_URL`, `getImageUrl` (L14: passes through `http/https/data:` URLs, prepends `BACKEND_URL` otherwise).
  * Request interceptor (L25–31): Attaches `Authorization: Bearer ${token}`.
  * Response interceptor (L33–100): Retries cold-start `GET` (3x) and `/public/ping` (10x) on `ECONNABORTED`/no response/`429`/`502`/`503`/`504`/timeout (`4000ms` delay on 429, `3000ms` otherwise). Outside `/auth/`: if error mentions `blocked`/`locked`, sets `localStorage.userBlocked = 'true'` & dispatches `userBlocked`; wipes storage and redirects `/login` only on `401` or empty-message `403` (preserves authenticated session when backend returns a business `403` reason).
  * Helpers: `isColdStartError` (L95), `pingBackend` (L111: 15 attempts x 3s), background `/public/ping` on import (L124).
* **`authService.ts`** (`55 lines`): `login` (L3), `sendOtp` (L8), `sendForgotPasswordOtp` (L13), `resetPassword` (L18), `registerUser` (L23: builds `FormData`, sets both `gameLevel` & `game_level`), `getAllUsers` (L40), `blockUser` (L45), `unblockUser` (L49), `deleteUser` (L53).
* **`tournamentService.ts`** (`87 lines`): `getAllTournaments` (L3), `createTournament` (L8), `registerForTournament` (L13), `registerSolo` (L18), `joinTournamentViaInvite` (L24), `getMyRegisteredTournaments` (L29), `getRegistrationsForTournament` (L34), `getRegisteredTeamsForParticipant` (L39), `cancelTournament` (L44), `rescheduleTournament` (L49), `removeTeamFromTournament` (L54), `deleteTournament` (L59), `updateTournamentResults` (L64), `getTournamentResults` (L69), `getUserRegisteredTournaments` (L74), `updateRoomCredentials` (L79), `getRoomCredentials` (L84).
* **`walletService.ts`** (`128 lines`): Exports interfaces `Wallet`, `Transaction`, `RazorpayOrder`, `RazorpayVerificationRequest`, `WithdrawRequest`, `PaymentSettings`, and functions `getWalletBalance` (L17), `getTransactionHistory` (L22), `depositFunds` (L27), `createRazorpayOrder` (L46), `verifyRazorpayPayment` (L51), `withdrawFunds` (L65), `getUserTransactionHistory` (L70), `getUserWalletBalance` (L75), `getPendingDeposits` (L80), `verifyPendingDeposit` (L85), `getPendingWithdrawals` (L90), `verifyPendingWithdrawal` (L95), `getPublicPaymentSettings` (L105), `updatePaymentSettings` (L110), `getAllAdmins` (L115), `updateUserRoleAndPermissions` (L120), `confirmSuperAdminPromotion` (L125).
* **`teamService.ts`** (`36 lines`): `getAllTeams` (L3), `createTeam` (L8), `getMyTeams` (L13), `getTeamMembers` (L18), `removeTeamMember` (L23), `joinTeam` (L28), `deleteTeam` (L33).
* **`supportService.ts`** (`21 lines`): `createSupportTicket` (L3), `getUserSupportTickets` (L8), `getAdminSupportTickets` (L13), `replyToSupportTicket` (L18).
* **`notificationService.ts`** (`16 lines`): `getUserNotifications` (L3), `markNotificationAsRead` (L8), `markAllNotificationsAsRead` (L13).

### Shared UI Components (`frontend/src/components/`)
* **`LoadingSpinner.tsx`** (`42 lines`): Rotating `obitoloo.png` logo (`size=48`, `fullScreen`, `className`).
* **`Pagination.tsx`** + **`utils/pagination.ts`**: Reusable client-side pagination bar & clamping slice helper (`paginateItems`), hidden when `totalItems <= pageSize` and applied across Arena & Admin/Player tables and lists.
* **`TournamentCard.tsx`** (`262 lines`):
  * Derived flags (L19–21): `isRegistrationClosed`, `isLive` (`status` includes `'live'`), `isFinished` (`status === 'Finished'`).
  * Sections: Banner w/ map bg & status badge + Admin delete icon (L32–71) -> Title & description (L73–75) -> Prize Pool & Entry Fee cards (L78–89) -> 1st/2nd/3rd/Kill prize pills (L92–115) -> Map/Mode/Min-Level strip (L117–127) -> Match timing & registration closing time (L129–140) -> Slot progress bar (L143–160) -> Action buttons (L163–258): Finished shows `Participants` + `Results`; Active shows `Participants` + either [`TeamMembers` icon + `Get ID & PWD`] (when `isUserRegistered`) or `Register` / `Closed`.
* **`ResultsModal.tsx`** (`229 lines`): `isKillOnly` check (L25–28) hides podium when top-3 prizes are zero. Podium 2nd/1st/3rd (L75–146) + ranked table (L149–223) displaying rank badge, team logo/name, slot, kills, and calculated `prizeWon`.
* **`TeamMembersModal.tsx`** (`135 lines`): Fetches `getTeamMembers(teamId)` when `isOpen && teamId` (L20–36), renders `/4 Members Joined` roster with Captain crown + Free Fire UID.

---

## 9. Frontend Pages, Hooks, Handlers & UI Sections (With Line Ranges)

### `App.tsx` (`509 lines`)
* **State**: `balance`, `isProfileDropdownOpen`, `isNotificationsOpen`, `isMobileMenuOpen`, `notifications`, `isBlocked`, `user`, `notificationsRef`, `profileRef`, `navModalPushedRef`.
* **Effects**:
  * L53–79: Document `mousedown`/`touchstart` outside `notificationsRef` & `profileRef`.
  * L83–106: `appNavModal` `history.pushState`/`popstate` synchronization for dropdowns & drawer.
  * L109–119: Base history injector (`appBaseSet`) ensuring deep-links have `/` behind them on system Back.
  * L136–142: Calls `initRealtimeSync(user?.email)`.
  * L144–183: Concurrent bootstrap (`getWalletBalance`, `getUserNotifications`, `/users/me`), notification permission prompt, `walletUpdated` & `notificationsUpdated` listeners + 30s notification poll.
  * L185–196: `userBlocked`/`userUnblocked` listeners.
* **Sections**: Header Navbar (L210–400), Notifications Bell Dropdown (L244–319), Profile Dropdown (L322–373), Backdrop Overlay (L403–415), Mobile Drawer (L418–451), Lazy `<Routes>` (L455–474), Blocked Account Modal (L478–503).

### `Home.tsx` (`278 lines`)
* **State**: `isLoggedIn`, `tournaments`. `fetchTournaments` filters active upcoming by `status !== 'Cancelled' && status !== 'Finished'` and `!matchTiming || matchTiming >= now` -> slices top 3 `fullMapTournaments` & `clashSquadTournaments` (L33–41).
* **Logged-In View (L43–212)**:
  * Header badge (`BATTLEGROUND SELECTION`, L51–57).
  * Tournament Mode Grid (`items-stretch`, L59–166): Left `Full Map Tournament` (`h-full`, `min-h-[40px] sm:min-h-[44px]` desc, 3 equal-height `h-[92px] sm:h-[104px]` cards for Solo/Duo/Squad) & Right `Clash Squad Tournament` (`h-full`, `h-[92px] sm:h-[104px]` Squad Battle link button).
  * Dynamic Tournament Lists (L168–209): Upcoming Full Map & Clash Squad `<TournamentCard>` rows.
* **Logged-Out View (L214–277)**: Ambient glow + Hero CTA (`Get Started for Free`, `View Tournaments`) + 3 Feature Cards.

### Auth Pages (`Login.tsx`, `Signup.tsx`, `ForgotPassword.tsx`, `MakeSuperAdminPage.tsx`)
* **`Login.tsx` (`181 lines`)**: Mount pings `/public/ping` (L17–20). `handleLogin` (L22–64) stores `token` & `user`, redirects `/`, handles Render cold starts with `isColdStartError` -> `pingBackend()` -> automatic retry. Card layout centered (`p-5 sm:p-8 md:p-10`, vertical logo header L78–89, form L103–173).
* **`Signup.tsx` (`403 lines`)**: 60s `otpCountdown` timer (L29–35). Handlers: `handleChange` (L37), `handleSendOtp` (L56: requires `@gmail.com`), `removeAvatar` (L82), `handleSignup` (L87: validates `@gmail.com` + >8 char/letter/number/special password -> `registerUser` -> redirects `/login`). UI (L135–401) includes collapsible `otpSent` input, Admin Verified notice box, optional avatar/IGN/UID/Level fields.
* **`ForgotPassword.tsx` (`267 lines`)**: 2-step state (`step 1` Request OTP `handleRequestOtp` L27, `step 2` Reset `handleResetPassword` L46 with 4 live complexity indicators L20–25 & checklist L201–236).
* **`MakeSuperAdminPage.tsx` (`127 lines`)**: Mount calls `GET /auth/make-super-admin?email=` (L21–42) then polls `GET /auth/super-admin-status?email=` every 2s (L45–66) until `role === 'ROLE_SUPER_ADMIN'`, stores JWT/user, redirects `/admin/dashboard`.

### `TournamentList.tsx` (`870 lines`)
* **Filters & Data**: `getInitialFilter` maps `?mode=` URL params (`clash-squad`, `full-map-solo`, `full-map-duo`, `full-map-squad`, `live`, `registered`). Splits filtered tournaments into `upcomingTournaments` (L346), `liveTournaments` (L349: started & active, OR `Finished` within 10 mins), `finishedTournaments` (L360: shown 10 mins after `updatedAt`). Listens to `tournamentsUpdated` (L190).
* **Handlers**: `openRegisterModal` (L197: fetches wallet balance, chooses `'solo'` or `'select'`), `handleSoloRegister` (L220), `handleCreateAndRegister` (L237: calls `createTeam` then `registerForTournament`, cleaning up orphaned team via `deleteTeam` on failure), `handleJoinViaInvite` (L275), `openParticipantsModal` (L301), `openResultsModal` (L318), `handleGetRoomCredentials` (L130), `handleOpenTeamMembers` (L120), `handleDeleteTournament` (L367).
* **System Back Guard**: `modalPushedRef` (`L80-118`) watches all 5 modals.
* **JSX**: Filter pills bar (L385–422), Upcoming/Live/Finished sections (L433–500), Registration Modal (L503–704), Participants Modal (L706–764), Room Credentials Modal (L766–849), `ResultsModal` (L851–859), `TeamMembersModal` (L861–867).

### Teams, Wallet, Profile, History, Support & Live Match
* **`CreateTeam.tsx` (`314 lines`)**: Safe-parses `user` & checks `hasGameProfile` (L27). Handlers: `handleSubmit` (`createTeam`, L44), `handleJoinSubmit` (`joinTeam`, L60). Views: Warning banner if profile unset (L111–125), `Your Teams` list with Copy `Team ID` & `Invite Code` (L128–177), Join form (L207–249), Create form (L250–309).
* **`TeamDetails.tsx` (`261 lines`)**: Fetches via `getMyTeams()` + `getTeamMembers(id)` (L24–47). Handlers: `handleRemoveMember` (L49), `handleLeaveTeam` (L60), `handleDeleteTeam` (L74). `isCaptain` (L109–111) toggles Delete vs Leave & member remove button; case-insensitive Captain crown check (`L239`). Shareable Invite Code & Team ID cards (L144–193).
* **`WalletDashboard.tsx` (`615 lines`)**: Fetches `getWalletBalance`, `getTransactionHistory`, `getPublicPaymentSettings`; subscribes to `walletUpdated` (L45–64). Handlers: `handleDeposit` (L82: validates 12-digit numeric UTR), `handleWithdraw` (L106: validates balance & UPI `@` or Bank Account >=9 + Holder + 11-char IFSC), `copyUpiId` (L168). UI: Balance Card (L201), Security Info (L249), Transaction History (L271), Deposit Modal (L331: `'amount'` step L347 -> `'upi-qr'` step L394), Withdraw Modal (L475: `UPI`/`BANK` toggle).
* **`EditProfile.tsx` (`334 lines`)**: Fetches `/users/me` (L23–56). `compressImageFile` (L58–109: scales to 500px JPEG 0.85 via canvas), `handleFileChange` (L111), `handleSubmit` (`POST /users/profile` FormData, L126–164, reloads `/profile/edit`). Status pill & pending info banner (`L215-245`).
* **`MatchHistory.tsx` (`434 lines`)**: Calls `getMyRegisteredTournaments` (L45–57), splits `finishedTournaments` (L93) & `activeTournaments` (L94). Team credential bar inside cards w/ `TeamMembersModal` trigger & invite code copy. Modals: `ResultsModal` (L331), Room Credentials Modal (L341), `TeamMembersModal` (L422).
* **`Support.tsx` (`254 lines`)**: Subscribes to `supportUpdated` (L33–45). Handlers: `handleSubmit` (`createSupportTicket`, L47), `toggleExpand` (L71). Left column Ticket Form (L87–145), Right column Expandable Ticket List (L147–250).
* **`LiveMatch.tsx` (`222 lines`)**: Checks participant status via `getRegisteredTeamsForParticipant` (L35–48); blocks non-participants (L105–116). Connects SockJS STOMP client subscribing to `/topic/tournament/${tournamentId}` and publishing to `/app/chat/${tournamentId}` (`handleSendMessage`, L82–97). Left stream/leaderboard placeholder + Right live chat panel.
* **`AdminTournamentCreate.tsx` (`347 lines`)**: State `formData` (L13–27: `name`, `description`, `entryFee`, `prizePool`, `gameMap` default `'BERMUDA'`, `gameMode` default `'Clash Squad'`, `minLevel` `'1'`, `matchTiming`, `registrationClosingTime`, optional prizes). `handleSubmit` (L36–66) appends `:00` to `datetime-local` values if length 16, calls `createTournament`, redirects `/tournaments`.

### `AdminDashboard.tsx` (`3170 lines`)
* **Permission & Routing Core**:
  * L93: `isSuperAdmin = currentUser?.role === 'ROLE_SUPER_ADMIN'`.
  * L106–116: `hasPermission(permKey)` (`useCallback`; `true` for SuperAdmin, `false` if non-admin or null/empty `permissions`, trims/splits CSV for `ROLE_ADMIN`).
  * L118–144: `getInitialAdminView()`, `VALID_ADMIN_TABS`, `?tab=` query-param sync (`adminView` / `setAdminView`).
  * L338–344: Non-admin redirect to `/`.
  * L346–364: Per-tab data fetch trigger on `adminView` change.
* **Real-Time Sync, Polling & Push Alerts**:
  * L415–444: `fetchAllPendingRequests` (`useCallback`) silent-fetches pending deposits, withdrawals, support tickets, game verifications on mount, on `adminUpdated` event, and every `12000ms`.
  * L446–488: Compares `lastCountsRef` -> fires `sendAppNotification` when pending counts rise.
  * L912–925: `renderRedDotBadge(count)` renders pulsing badge on tabs.
* **System Back Guard**: L271–321 (`adminModalPushedRef`) handles Back button for all 10 modals.
* **All 8 Tab Sections**:
  1. **`tournaments`** (L1112–1409): `tab` `'active'`/`'history'`, `fetchTournaments` (L654), `handleSelectTournament` (L770), `openRoomCredentialsModal` / `handleSaveRoomCredentials` (L54–76), `openResultsModal` / `handleSubmitResults` (L844–887), `handleCancelTournament` (L783), `handleDeleteTournament` (L798), `handleReschedule` (L813), `handleViewMembers` (L830), `handleRemoveTeam` (L889). Searchable table (`regSearchQuery`) with copyable UID.
  2. **`users`** (L1410–1637): `userStats` `useMemo` (L177–195: `< 5 * 60 * 1000ms` online threshold) rendered in single-row 3-column grid (L1413–1452). Searchable user directory table (`userSearchQuery`) w/ `handleViewUserProfile` (L745), `handleBlockUser` (L715), `handleUnblockUser` (L725), `handleDeleteUser` (L735), `handleOpenEditAdminModal` (L532).
  3. **`support`** (L1638–1779): Single-row 3-column ticket stats bar (L1641–1690), status filter `all`/`pending`/`resolved`, table + `handleSendReply` (L698).
  4. **`deposits`** (L1780–1894): `fetchPendingDeposits` (L590), table with copyable UTR & `handleVerifyDeposit(id, true/false)` (L609).
  5. **`withdrawals`** (L1895–2102): `fetchPendingWithdrawals` (L622), regex-parses `description` (L1965–2073) for UPI ID or Bank `A/C No` / `Holder` / `IFSC` copy buttons & `handleVerifyWithdrawal(id, true/false)` (L641).
  6. **`game-verifications`** (L2103–2215): `fetchGameVerifications` (L366), cards comparing current vs requested IGN/UID/Level, `handleApproveGameVerification` (L385), `handleRejectGameVerification` (L398).
  7. **`payment-settings`** (L2216–2292, SuperAdmin only): `fetchPaymentSettings` (L490), `compressImageFile` (L200: 600px JPEG), `handleSavePaymentSettings` (L500).
  8. **`access-control`** (L2293–2383, SuperAdmin only): `fetchAdmins` (L520), `Promote Player` trigger, role/permission directory table, `handleOpenEditAdminModal` (L532), `togglePermission` (L538), `handleSaveAdminRoleAndPermissions` (L546), `handleConfirmSuperAdminPromotion` (L570).
* **All 10 Modals**:
  * Edit Admin Access (L2387–2459), Promote Player Picker (L2462–2518), Reschedule (L2521–2540), Team Members (L2543–2589), Update Results (L2592–2718), Support Ticket Reply (L2721–2779), User Profile Details w/ Wallet + Stats + Transactions/Tournaments tabs (L2782–2971), Room Credentials (L2974–3027), Super Admin Security Confirmation Code (L3030–3099), Reject Game Verification Reason (L3102–3164).

* **`AdminDashboard.tsx`**:
  * Extended with `'arenas'` tab (`AdminArenasTab.tsx`, `AdminArenaCreateModal.tsx`, `AdminArenaRoundManager.tsx`) permitting `ROLE_SUPER_ADMIN` or `ROLE_ADMIN` with `MANAGE_TOURNAMENTS` / `MANAGE_ARENAS`.
* **`Home.tsx` & Player Arena Routes (`App.tsx`)**:
  * Conditional Top-of-Home Arena Poster Showcase renders ONLY when `getPublicArenas()` returns `>= 1` non-`DRAFT`, non-`CANCELLED` Arena; links to `/arenas` (`ArenasList.tsx`) and `/arenas/:id` (`ArenaDetail.tsx`) backed by `arenaService.ts` and STOMP `/topic/arenas` (`arenasUpdated`).
  * Backend controllers `ArenaController` & `ArenaRoundController` (`/api/v1/arenas/**`) + services (`ArenaAuditService`, `ArenaServiceImpl`, `ArenaCalculatorService`, `ArenaShuffleService`, `ArenaScoringService`, `ArenaEliminationService`), with idempotent wallet charge/refund keys `ARENA_<aid8>_<atId8>` / `ARENA_REFUND_<aid8>_<atId8>`.

---

## 10. Critical Invariants & Known Quirk Register

1. **History API Modal/Back-Button Coupling**: `App.tsx` (L83–119), `TournamentList.tsx` (L80–118), and `AdminDashboard.tsx` (L271–321) manage coordinated `popstate` listeners & `{ appBaseSet }` / `{ appNavModal }` / `{ tournamentModal }` / `{ adminModal }` state flags. Keep modal state flags inside those `useEffect` dependencies when adding new modals.
2. **Idempotent Payment, Refund & Prize Reference Keys**:
   * Registration fee: `TOUR_<tid8>_TEAM_<teamid8>` / `TOUR_<tid8>_SOLO_<uid8>`.
   * Refunds (cancel, delete, remove team): `REFUND_<tid8>_<teamid8>` checked with `transactionRepository.existsByPaymentReference(...)`. Always credits the **captain** (not all squad members).
   * Prize distribution: `PRIZE_<tid8>_<teamid8>` guarded by `!alreadyFinished` (`"Finished".equalsIgnoreCase(status)`) and `!transactionRepository.existsByPaymentReference(prizeRef)`, publishing live `WALLET_UPDATE`.
3. **Live Match Chat STOMP Channel**: `ChatController.java` L16 broadcasts to `@SendTo("/topic/tournament/{tournamentId}")` and `LiveMatch.tsx` L59 subscribes to `/topic/tournament/${tournamentId}` via SockJS `/ws`. Keep both aligned if modifying match chat.
4. **Online/Offline 5-Minute Sync**: `JwtAuthFilter.java` L97 throttles `last_active_at` DB writes to once per `300s`; `AdminDashboard.tsx` L185 & L1516 checks `Date.now() - lastActiveAt < 5 * 60 * 1000`. Adjust both together if changing online window.
5. **Soft-Delete Filtering**: `BaseEntity.isDeleted` has no Hibernate `@Where`/`@SQLRestriction`. Always keep `.filter(x -> !Boolean.TRUE.equals(x.getIsDeleted()))` / `is_deleted = false` when querying `tournaments` or `users`.
6. **Uniform Sub-Admin Permission Semantics**: `User.hasPermission`, `AdminDashboard.hasPermission`, and all backend service `verifyPermission` helpers deny `ROLE_ADMIN` when `permissions` is null/empty and return `false` for non-admins. Keep `ROLE_ADMIN` permission CSV explicitly populated (`MANAGE_*`).
7. **Compatibility & Remaining Dormant Features**:
   * `TeamMembersModal.tsx` (`L110`, `L121`) and `TeamDetails.tsx` (`L239`) compare `memberRole?.toLowerCase() === 'captain'` to support both legacy Solo `"CAPTAIN"` DB rows and `"Captain"`.
   * `TournamentList.handleCreateAndRegister` (`L237-273`) cleans up newly created orphan teams (`deleteTeam`) if `registerForTournament` fails for a non-"already registered" reason.
   * `TournamentDto.registeredCount` / `maxCapacity` only exclude teams when `TournamentRegistration` rows are deleted (e.g. `removeTeamFromTournament` / `refundAllRegisteredTeams` call `delete`/`deleteAll`).
   * **UI Unused / Dormant Backend Features**: `MatchController`/`MatchServiceImpl`, `ChatMessageRepository`, Razorpay UI flow (`WalletController` `/razorpay-order` & `/verify-payment` + `walletService.ts`), and the `"Cancelled"` recovery inside `rescheduleTournament` (whose registrations were already deleted during `cancelTournament`).
