import API from './api';

export type ArenaTeamType = 'SOLO' | 'DUO' | 'SQUAD';
export type ArenaStatus =
  | 'DRAFT'
  | 'REGISTRATION_OPEN'
  | 'REGISTRATION_CLOSED'
  | 'MODE_SELECTED'
  | 'ROUND_IN_PROGRESS'
  | 'ROUND_COMPLETED'
  | 'ARENA_COMPLETED'
  | 'CANCELLED';
export type ArenaMatchMode = 'CLASH_SQUAD' | 'FULL_MAP';
export type ArenaAdvancementType = 'POINT_BASED' | 'ELIMINATION';
export type ArenaShuffleStrategy = 'RANDOM' | 'STRENGTH_BALANCED';
export type ArenaMatchKind = 'REGULAR' | 'FILLER' | 'CHALLENGE';
export type ArenaMatchStatus = 'SCHEDULED' | 'RESULTS_SUBMITTED' | 'VERIFIED' | 'DISPUTED';
export type ArenaRoundStatus = 'IN_PROGRESS' | 'COMPLETED';

export interface ArenaScoringConfig {
  csTargetRounds?: number;
  csWinPoints: number;
  csCloseLossPoints: number;
  csCloseLossMinRounds: number;
  csLossPoints: number;
  placementPoints: Record<string, number>;
  killPoints: number;
  booyahBonus: number;
}

export interface ArenaEliminationRules {
  advanceTopN?: number | null;
  advancePercentage?: number | null;
  minPointsThreshold?: number | null;
  eliminateBottomN?: number | null;
  topKPerLobby?: number | null;
  autoEliminateZeroPoints?: boolean;
  summary?: string;
}

export interface ArenaDto {
  id: string;
  name: string;
  description: string;
  posterUrl?: string | null;
  teamType: ArenaTeamType;
  status: ArenaStatus;
  matchMode?: ArenaMatchMode | null;
  advancementType: ArenaAdvancementType;
  entryFee: number;
  prizePool: number;
  firstPrize?: number;
  secondPrize?: number;
  thirdPrize?: number;
  prizesDistributed?: boolean;
  winnerTeamId?: string | null;
  winnerTeamName?: string | null;
  secondPlaceTeamId?: string | null;
  secondPlaceTeamName?: string | null;
  thirdPlaceTeamId?: string | null;
  thirdPlaceTeamName?: string | null;
  completedAt?: string | null;
  completedAtEpochMs?: number | null;
  hiddenFromHome?: boolean;
  minLevel: number;
  minTeams: number;
  maxTeams?: number | null;
  matchesPerTeam?: number | null;
  lobbySize: number;
  finalistCount: number;
  totalRounds?: number | null;
  currentRoundNo: number;
  restGapMinutes: number;
  shuffleStrategy: ArenaShuffleStrategy;
  scoringConfig?: ArenaScoringConfig;
  eliminationRules?: ArenaEliminationRules;
  regOpenAt?: string | null;
  regCloseAt?: string | null;
  startAt?: string | null;
  myMatchScheduledAt?: string | null;
  myMatchRoundNo?: number | null;
  myMatchLobbyNo?: number | null;
  registeredTeamCount: number;
  activeTeamCount: number;
  createdAt?: string;
  updatedAt?: string;
  isUserRegistered?: boolean;
  myArenaTeamId?: string | null;
  myTeamStatus?: string | null;
  myEliminatedInRound?: number | null;
}

export interface ArenaCreateRequest {
  name: string;
  description?: string;
  posterUrl?: string | null;
  teamType: ArenaTeamType;
  matchMode?: ArenaMatchMode;
  advancementType: ArenaAdvancementType;
  entryFee: number;
  prizePool: number;
  firstPrize?: number;
  secondPrize?: number;
  thirdPrize?: number;
  minLevel: number;
  minTeams: number;
  maxTeams?: number | null;
  matchesPerTeam?: number | null;
  lobbySize?: number | null;
  finalistCount?: number | null;
  totalRounds?: number | null;
  restGapMinutes?: number;
  shuffleStrategy?: ArenaShuffleStrategy;
  scoringConfig?: ArenaScoringConfig;
  eliminationRules?: ArenaEliminationRules;
  regOpenAt?: string | null;
  regCloseAt?: string | null;
  startAt?: string | null;
  publishNow?: boolean;
}

export interface ArenaMemberDto {
  userId: string;
  gameName: string;
  freeFireUid: string;
  gameLevel: number;
  avatarUrl?: string | null;
  memberRole: string;
  joinedAt?: string;
}

export interface ArenaTeamDto {
  id: string;
  arenaId: string;
  sourceTeamId?: string | null;
  captainId?: string | null;
  captainName?: string | null;
  teamName: string;
  inviteCode?: string | null;
  status: string;
  paymentStatus: string;
  entryFeePaid: number;
  eliminatedInRound?: number | null;
  seed?: number | null;
  unpairedCount: number;
  fillerCount: number;
  challengeCount: number;
  hasBeenChallenged: boolean;
  members: ArenaMemberDto[];
  createdAt?: string;
}

export interface ArenaRoundPreviewDto {
  activeTeamCount: number;
  matchMode: ArenaMatchMode;
  advancementType: ArenaAdvancementType;
  lobbySize: number;
  matchesPerTeam: number;
  suggestedRounds: number;
  lobbiesPerRound: number;
  regularMatchesPerRound: number;
  willHaveUnpairedTeam: boolean;
  willCreateFillerMatch: boolean;
  willCreateChallengeMatch: boolean;
  lobbySizesPreview: number[];
  estimatedDurationMinutes: number;
  warnings: string[];
}

export interface ArenaMatchResultDto {
  id: string;
  matchId: string;
  arenaTeamId: string;
  teamName: string;
  placement?: number | null;
  kills: number;
  roundsWon: number;
  deciderWinner: boolean;
  isBooyah: boolean;
  isForfeit: boolean;
  bonusPoints: number;
  points: number;
  countsForStandings: boolean;
  screenshotUrl?: string | null;
  verifiedByEmail?: string | null;
  verifiedAt?: string | null;
  editReason?: string | null;
}

export interface ArenaMatchDto {
  id: string;
  arenaId: string;
  roundId: string;
  roundNo: number;
  lobbyNo: number;
  matchKind: ArenaMatchKind;
  teamAId?: string | null;
  teamAName?: string | null;
  teamBId?: string | null;
  teamBName?: string | null;
  countsForTeamId?: string | null;
  countsForTeamName?: string | null;
  winnerId?: string | null;
  winnerName?: string | null;
  roomId?: string | null;
  roomPassword?: string | null;
  scheduledAt?: string | null;
  isSchedulePublished?: boolean;
  status: ArenaMatchStatus;
  disputeReason?: string | null;
  forfeitTeamId?: string | null;
  participants: Array<{
    arenaTeamId: string;
    teamName: string;
    slotNo: number;
    teamStatus: string;
  }>;
  results: ArenaMatchResultDto[];
}

export interface ArenaRoundDto {
  id: string;
  arenaId: string;
  roundNo: number;
  status: ArenaRoundStatus;
  shuffleSeed: number;
  finalLobby: boolean;
  matches: ArenaMatchDto[];
  proposedAdvancementJson?: string | null;
  createdAt?: string;
}

export interface ArenaStandingDto {
  arenaTeamId: string;
  teamName: string;
  teamStatus: string;
  eliminatedInRound?: number | null;
  totalPoints: number;
  booyahs: number;
  kills: number;
  roundDiff: number;
  matchesPlayed: number;
  bestLastPlacement?: number | null;
  teamRank?: number | null;
  unpairedCount: number;
  fillerCount: number;
  challengeCount: number;
}

export interface CandidateTeamDto {
  arenaTeamId: string;
  teamName: string;
  rank?: number | null;
  totalPoints: number;
  booyahs: number;
  kills: number;
  roundPoints: number;
  reason: string;
}

export interface AdvancementProposalDto {
  arenaId: string;
  roundId: string;
  roundNo: number;
  arenaCompletable: boolean;
  finalLobbyNext: boolean;
  proposedChampionTeamId?: string | null;
  proposedChampionTeamName?: string | null;
  advancingTeams: CandidateTeamDto[];
  eliminatedTeams: CandidateTeamDto[];
  summary: string;
}

export interface ArenaPlayerMatchViewDto {
  registered: boolean;
  myTeam?: ArenaTeamDto | null;
  myStanding?: ArenaStandingDto | null;
  eliminated?: boolean;
  eliminatedInRound?: number | null;
  currentRoundNo?: number;
  myMatches?: ArenaMatchDto[];
  activeMatch?: ArenaMatchDto | null;
}

export interface ArenaAuditLogDto {
  id: string;
  arenaId: string;
  actorEmail: string;
  action: string;
  beforeJson?: string | null;
  afterJson?: string | null;
  reason?: string | null;
  createdAt: string;
}

export const defaultArenaScoringConfig = (): ArenaScoringConfig => ({
  csTargetRounds: 8,
  csWinPoints: 2,
  csCloseLossPoints: 0.5,
  csCloseLossMinRounds: 3,
  csLossPoints: 0,
  placementPoints: {
    '1': 12,
    '2': 9,
    '3': 8,
    '4': 7,
    '5': 6,
    '6': 5,
    '7': 4,
    '8': 3,
    '9': 2,
    '10': 1,
  },
  killPoints: 1,
  booyahBonus: 0,
});

// Public / Player API
export const getPublicArenas = async (): Promise<ArenaDto[]> => {
  const { data } = await API.get('/arenas');
  return data;
};

export const getPublicArenaById = async (id: string): Promise<ArenaDto> => {
  const { data } = await API.get(`/arenas/public/${id}`);
  return data;
};

export const getPublicArenaTeams = async (id: string): Promise<ArenaTeamDto[]> => {
  const { data } = await API.get(`/arenas/public/${id}/teams`);
  return data;
};

export const getPublicArenaRounds = async (id: string): Promise<ArenaRoundDto[]> => {
  const { data } = await API.get(`/arenas/public/${id}/rounds`);
  return data;
};

export const getArenaLeaderboard = async (
  id: string,
  view: 'OVERALL' | 'REMAINING' | 'ROUND' = 'OVERALL',
  roundNo?: number
): Promise<ArenaStandingDto[]> => {
  const { data } = await API.get(`/arenas/${id}/leaderboard`, {
    params: { view, ...(roundNo !== undefined ? { roundNo } : {}) },
  });
  return data;
};

export const getMyArenaMatch = async (id: string): Promise<ArenaPlayerMatchViewDto> => {
  const { data } = await API.get(`/arenas/${id}/my-match`);
  return data;
};

export const registerSoloArena = async (id: string): Promise<ArenaTeamDto> => {
  const { data } = await API.post(`/arenas/${id}/register-solo`);
  return data;
};

export const registerTeamArena = async (
  id: string,
  payload: { teamId?: string; teamName?: string }
): Promise<ArenaTeamDto> => {
  const { data } = await API.post(`/arenas/${id}/register`, payload);
  return data;
};

export const joinArenaViaInvite = async (id: string, inviteCode: string): Promise<ArenaTeamDto> => {
  const { data } = await API.post(`/arenas/${id}/join-via-invite`, { inviteCode });
  return data;
};

export const withdrawArena = async (id: string): Promise<void> => {
  await API.post(`/arenas/${id}/withdraw`);
};

export const flagMatchDispute = async (matchId: string, reason: string): Promise<ArenaMatchDto> => {
  const { data } = await API.post(`/arenas/matches/${matchId}/dispute`, { reason });
  return data;
};

// Admin API
export const getAdminArenas = async (): Promise<ArenaDto[]> => {
  const { data } = await API.get('/arenas/admin/all');
  return data;
};

export const createArena = async (payload: ArenaCreateRequest): Promise<ArenaDto> => {
  const { data } = await API.post('/arenas', payload);
  return data;
};

export const updateArena = async (id: string, payload: ArenaCreateRequest): Promise<ArenaDto> => {
  const { data } = await API.put(`/arenas/${id}`, payload);
  return data;
};

export const uploadArenaPoster = async (id: string, file: File): Promise<ArenaDto> => {
  const formData = new FormData();
  formData.append('poster', file);
  const { data } = await API.post(`/arenas/${id}/poster`, formData);
  return data;
};

export const openArenaRegistration = async (id: string): Promise<ArenaDto> => {
  const { data } = await API.post(`/arenas/${id}/open-registration`);
  return data;
};

export const closeArenaRegistration = async (id: string): Promise<ArenaDto> => {
  const { data } = await API.post(`/arenas/${id}/close-registration`);
  return data;
};

export const cancelArena = async (id: string, reason: string): Promise<ArenaDto> => {
  const { data } = await API.post(`/arenas/${id}/cancel`, { reason });
  return data;
};

export const deleteArena = async (id: string): Promise<void> => {
  await API.delete(`/arenas/${id}`);
};

export const getArenaRegistrationsAdmin = async (id: string): Promise<ArenaTeamDto[]> => {
  const { data } = await API.get(`/arenas/${id}/registrations`);
  return data;
};

export const previewArenaSchedule = async (
  id: string,
  params: {
    matchMode?: ArenaMatchMode;
    advancementType?: ArenaAdvancementType;
    matchesPerTeam?: number;
    lobbySize?: number;
    totalRounds?: number;
  }
): Promise<ArenaRoundPreviewDto> => {
  const { data } = await API.get(`/arenas/${id}/preview`, { params });
  return data;
};

export const selectArenaMode = async (
  id: string,
  payload: {
    matchMode: ArenaMatchMode;
    advancementType: ArenaAdvancementType;
    matchesPerTeam?: number;
    lobbySize?: number;
    finalistCount?: number;
    totalRounds?: number | null;
    restGapMinutes?: number;
    shuffleStrategy?: ArenaShuffleStrategy;
    scoringConfig?: ArenaScoringConfig;
    eliminationRules?: ArenaEliminationRules;
  }
): Promise<ArenaDto> => {
  const { data } = await API.post(`/arenas/${id}/select-mode`, payload);
  return data;
};

export const generateNextArenaRound = async (id: string, seed?: number): Promise<ArenaRoundDto> => {
  const { data } = await API.post(`/arenas/${id}/rounds/generate`, seed !== undefined ? { seed } : {});
  return data;
};

export const updateMatchRoom = async (
  matchId: string,
  payload: { roomId: string; roomPassword: string; scheduledAt?: string }
): Promise<ArenaMatchDto> => {
  const { data } = await API.post(`/arenas/matches/${matchId}/room`, payload);
  return data;
};

export const submitMatchResults = async (
  matchId: string,
  payload: {
    forfeitTeamId?: string | null;
    editReason?: string;
    verifyImmediately?: boolean;
    results: Array<{
      arenaTeamId: string;
      placement?: number | null;
      kills: number;
      roundsWon?: number;
      deciderWinner?: boolean;
      isForfeit?: boolean;
      bonusPoints?: number;
    }>;
  }
): Promise<ArenaMatchDto> => {
  const { data } = await API.post(`/arenas/matches/${matchId}/results`, payload);
  return data;
};

export const verifyArenaMatch = async (matchId: string): Promise<ArenaMatchDto> => {
  const { data } = await API.post(`/arenas/matches/${matchId}/verify`);
  return data;
};

export const forfeitArenaMatchTeam = async (
  matchId: string,
  forfeitTeamId: string,
  reason: string
): Promise<ArenaMatchDto> => {
  const { data } = await API.post(`/arenas/matches/${matchId}/forfeit`, { forfeitTeamId, reason });
  return data;
};

export const completeArenaRound = async (roundId: string): Promise<AdvancementProposalDto> => {
  const { data } = await API.post(`/arenas/rounds/${roundId}/complete`);
  return data;
};

export const confirmArenaAdvancement = async (
  roundId: string,
  payload: {
    advancingTeamIds: string[];
    eliminatedTeamIds: string[];
    championTeamId?: string | null;
    completeArena?: boolean;
    overrideReason?: string;
  }
): Promise<ArenaDto> => {
  const { data } = await API.post(`/arenas/rounds/${roundId}/advancement/confirm`, payload);
  return data;
};

export const rollbackArenaRound = async (roundId: string, reason: string): Promise<ArenaDto> => {
  const { data } = await API.post(`/arenas/rounds/${roundId}/rollback`, { reason });
  return data;
};

export const getArenaAuditLogs = async (id: string): Promise<ArenaAuditLogDto[]> => {
  const { data } = await API.get(`/arenas/${id}/audit`);
  return data;
};
