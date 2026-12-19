import { useState, useEffect, useCallback } from 'react';
import {
  Shuffle, Play, CheckCircle, AlertTriangle, RotateCcw, Key,
  Trophy, Award, History, ShieldAlert, X, Sliders, Flag, Ban, ChevronDown, ChevronUp
} from 'lucide-react';
import {
  type ArenaDto,
  type ArenaRoundDto,
  type ArenaMatchDto,
  type ArenaRoundPreviewDto,
  type ArenaStandingDto,
  type AdvancementProposalDto,
  type ArenaAuditLogDto,
  type ArenaMatchMode,
  type ArenaAdvancementType,
  type ArenaShuffleStrategy,
  type ArenaScoringConfig,
  type ArenaEliminationRules,
  defaultArenaScoringConfig,
  previewArenaSchedule,
  selectArenaMode,
  generateNextArenaRound,
  configureArenaPlayoffs,
  getPublicArenaRounds,
  getArenaLeaderboard,
  getArenaAuditLogs,
  updateMatchRoom,
  submitMatchResults,
  verifyArenaMatch,
  flagMatchDispute,
  forfeitArenaMatchTeam,
  completeArenaRound,
  confirmArenaAdvancement,
  rollbackArenaRound,
  isLeagueMatchKind,
  formatArenaMatchKindLabel,
} from '../../services/arenaService';
import Pagination from '../Pagination';
import ArenaPlayoffBracket from '../arena/ArenaPlayoffBracket';
import { paginateItems } from '../../utils/pagination';
import { formatArenaDateTime } from '../../utils/arenaDate';

interface Props {
  arena: ArenaDto;
  onRefreshArena: () => Promise<void>;
}

interface ScoreDraftRow {
  arenaTeamId: string;
  teamName: string;
  placement: string;
  kills: string;
  roundsWon: string;
  deciderWinner: boolean;
  isForfeit: boolean;
}

export default function AdminArenaRoundManager({ arena, onRefreshArena }: Props) {
  const [subTab, setSubTab] = useState<'rounds' | 'standings' | 'audit'>('rounds');
  const [rounds, setRounds] = useState<ArenaRoundDto[]>([]);
  const [standings, setStandings] = useState<ArenaStandingDto[]>([]);
  const [standingsView, setStandingsView] = useState<'OVERALL' | 'REMAINING' | 'ROUND'>('OVERALL');
  const [standingsRoundNo, setStandingsRoundNo] = useState<number>(1);
  const [auditLogs, setAuditLogs] = useState<ArenaAuditLogDto[]>([]);
  const [busy, setBusy] = useState(false);
  const [matchPages, setMatchPages] = useState<Record<string, number>>({});
  const [expandedMatches, setExpandedMatches] = useState<Record<string, boolean>>({});
  const [expandedRounds, setExpandedRounds] = useState<Record<string, boolean>>({});
  const [standingsPage, setStandingsPage] = useState(1);

  const toggleMatchDetails = (matchId: string) => {
    setExpandedMatches((prev) => ({ ...prev, [matchId]: !prev[matchId] }));
  };
  const toggleRoundDetails = (roundId: string) => {
    setExpandedRounds((prev) => ({ ...prev, [roundId]: !prev[roundId] }));
  };
  const [auditPage, setAuditPage] = useState(1);

  // Mode Wizard state
  const [wizardMode, setWizardMode] = useState<ArenaMatchMode>(arena.matchMode || 'FULL_MAP');
  const [wizardAdv, setWizardAdv] = useState<ArenaAdvancementType>(arena.advancementType || 'ELIMINATION');
  const [wizardMatchesPerTeam, setWizardMatchesPerTeam] = useState<number>(arena.matchesPerTeam || 3);
  const [wizardLobbySize, setWizardLobbySize] = useState<number>(arena.lobbySize || 13);
  const [wizardFinalistCount, setWizardFinalistCount] = useState<number>(arena.finalistCount || 13);
  const [wizardTotalRounds, setWizardTotalRounds] = useState<string>(arena.totalRounds ? String(arena.totalRounds) : '');
  const [wizardRestGap, setWizardRestGap] = useState<number>(arena.restGapMinutes ?? 10);
  const [wizardStrategy, setWizardStrategy] = useState<ArenaShuffleStrategy>(arena.shuffleStrategy || 'RANDOM');
  const [wizardRules, setWizardRules] = useState<ArenaEliminationRules>(arena.eliminationRules || {});
  const [wizardScoring, setWizardScoring] = useState<ArenaScoringConfig>(arena.scoringConfig || defaultArenaScoringConfig());
  const [preview, setPreview] = useState<ArenaRoundPreviewDto | null>(null);

  // Seed & Action modals
  const [customSeed, setCustomSeed] = useState('');
  const [roomMatch, setRoomMatch] = useState<ArenaMatchDto | null>(null);
  const [roomIdInput, setRoomIdInput] = useState('');
  const [roomPwdInput, setRoomPwdInput] = useState('');
  const [roomTimeInput, setRoomTimeInput] = useState('');

  const [scoreMatch, setScoreMatch] = useState<ArenaMatchDto | null>(null);
  const [scoreRows, setScoreRows] = useState<ScoreDraftRow[]>([]);
  const [scoreEditReason, setScoreEditReason] = useState('');

  const [proposal, setProposal] = useState<AdvancementProposalDto | null>(null);
  const [advancingIds, setAdvancingIds] = useState<Set<string>>(new Set());
  const [eliminatedIds, setEliminatedIds] = useState<Set<string>>(new Set());
  const [championOverrideId, setChampionOverrideId] = useState<string>('');
  const [completeArenaFlag, setCompleteArenaFlag] = useState<boolean>(false);
  const [overrideReason, setOverrideReason] = useState('');

  const [rollbackRound, setRollbackRound] = useState<ArenaRoundDto | null>(null);
  const [rollbackReason, setRollbackReason] = useState('');

  const loadWorkspace = useCallback(async () => {
    try {
      const [rds, lb, logs] = await Promise.all([
        getPublicArenaRounds(arena.id),
        getArenaLeaderboard(arena.id, standingsView, standingsView === 'ROUND' ? standingsRoundNo : undefined),
        getArenaAuditLogs(arena.id),
      ]);
      setRounds(rds);
      setStandings(lb);
      setAuditLogs(logs);
      if (rds.length > 0 && standingsRoundNo > rds.length) {
        setStandingsRoundNo(rds[rds.length - 1].roundNo);
      }
    } catch (err) {
      console.error('Failed loading Arena round workspace', err);
    }
  }, [arena.id, standingsView, standingsRoundNo]);

  useEffect(() => {
    loadWorkspace();
  }, [loadWorkspace]);

  const loadPreview = useCallback(async () => {
    if (arena.status !== 'REGISTRATION_CLOSED' && arena.status !== 'MODE_SELECTED') return;
    try {
      const res = await previewArenaSchedule(arena.id, {
        matchMode: wizardMode,
        advancementType: wizardAdv,
        matchesPerTeam: wizardMatchesPerTeam,
        lobbySize: wizardMode === 'CLASH_SQUAD' ? 2 : wizardLobbySize,
        totalRounds: wizardAdv === 'POINT_BASED' && wizardTotalRounds ? Number(wizardTotalRounds) : undefined,
      });
      setPreview(res);
    } catch (err) {
      console.error('Failed previewing arena schedule', err);
    }
  }, [arena.id, arena.status, wizardMode, wizardAdv, wizardMatchesPerTeam, wizardLobbySize, wizardTotalRounds]);

  useEffect(() => {
    loadPreview();
  }, [loadPreview]);

  const handleConfirmMode = async () => {
    setBusy(true);
    try {
      await selectArenaMode(arena.id, {
        matchMode: wizardMode,
        advancementType: wizardAdv,
        matchesPerTeam: wizardMatchesPerTeam,
        lobbySize: wizardMode === 'CLASH_SQUAD' ? 2 : wizardLobbySize,
        finalistCount: wizardMode === 'CLASH_SQUAD' ? 2 : wizardFinalistCount,
        totalRounds: wizardAdv === 'POINT_BASED' && wizardTotalRounds ? Number(wizardTotalRounds) : null,
        restGapMinutes: wizardRestGap,
        shuffleStrategy: wizardStrategy,
        scoringConfig:
          wizardMode === 'CLASH_SQUAD' && wizardAdv === 'POINT_BASED'
            ? { ...wizardScoring, csTargetRounds: 8 }
            : wizardScoring,
        eliminationRules: wizardRules,
      });
      await onRefreshArena();
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to confirm Arena mode');
    } finally {
      setBusy(false);
    }
  };

  const handleGenerateRound = async (forceTieBreaker = false) => {
    setBusy(true);
    try {
      const parsedSeed = customSeed.trim() ? Number(customSeed.trim()) : undefined;
      await generateNextArenaRound(arena.id, parsedSeed, forceTieBreaker);
      setCustomSeed('');
      await onRefreshArena();
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to generate round');
    } finally {
      setBusy(false);
    }
  };

  const handleConfigurePlayoffs = async (enabled: boolean, tieBreakerMode: 'STATS_FIRST' | 'MATCH_ON_POINTS_TIE') => {
    setBusy(true);
    try {
      await configureArenaPlayoffs(arena.id, enabled, tieBreakerMode);
      await onRefreshArena();
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to update Top-4 Playoff configuration');
    } finally {
      setBusy(false);
    }
  };

  const openRoomDialog = (m: ArenaMatchDto) => {
    setRoomMatch(m);
    setRoomIdInput(m.roomId || '');
    setRoomPwdInput(m.roomPassword || '');
    setRoomTimeInput(m.isSchedulePublished && m.scheduledAt ? m.scheduledAt.slice(0, 16) : '');
  };

  const handleSaveRoom = async () => {
    if (!roomMatch) return;
    if (!roomIdInput.trim() && !roomTimeInput) {
      alert('Please set a Scheduled Time or Room ID.');
      return;
    }
    setBusy(true);
    try {
      await updateMatchRoom(roomMatch.id, {
        roomId: roomIdInput.trim(),
        roomPassword: roomPwdInput.trim(),
        scheduledAt: roomTimeInput ? (roomTimeInput.length === 16 ? `${roomTimeInput}:00` : roomTimeInput) : undefined,
      });
      setRoomMatch(null);
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed saving match schedule / room details');
    } finally {
      setBusy(false);
    }
  };

  const openScoreDialog = (m: ArenaMatchDto) => {
    const existingByTeam = new Map(m.results.map((r) => [r.arenaTeamId, r]));
    const rows: ScoreDraftRow[] = m.participants.map((p, idx) => {
      const prev = existingByTeam.get(p.arenaTeamId);
      return {
        arenaTeamId: p.arenaTeamId,
        teamName: p.teamName,
        placement: prev?.placement ? String(prev.placement) : String(idx + 1),
        kills: prev ? String(prev.kills) : '0',
        roundsWon: prev ? String(prev.roundsWon) : '0',
        deciderWinner: Boolean(prev?.deciderWinner),
        isForfeit: Boolean(prev?.isForfeit),
      };
    });
    setScoreMatch(m);
    setScoreRows(rows);
    setScoreEditReason('');
  };

  const handleSaveScores = async () => {
    if (!scoreMatch) return;
    if (
      arena.matchMode === 'CLASH_SQUAD' &&
      scoreRows.length === 2 &&
      !scoreRows[0].isForfeit &&
      !scoreRows[1].isForfeit &&
      Number(scoreRows[0].roundsWon || 0) === Number(scoreRows[1].roundsWon || 0)
    ) {
      alert('Rounds Won cannot be equal in Clash Squad. Enter the higher Rounds Won for the winning team.');
      return;
    }
    if (
      arena.matchMode === 'CLASH_SQUAD' &&
      arena.advancementType === 'POINT_BASED' &&
      scoreRows.some((r) => !r.isForfeit && (Number(r.roundsWon || 0) < 0 || Number(r.roundsWon || 0) > 8))
    ) {
      alert('Clash Squad (Point Based) rounds won must be between 0 and 8.');
      return;
    }
    setBusy(true);
    try {
      await submitMatchResults(scoreMatch.id, {
        editReason: scoreEditReason || undefined,
        verifyImmediately: true,
        results: scoreRows.map((r) => ({
          arenaTeamId: r.arenaTeamId,
          placement: r.placement ? Number(r.placement) : undefined,
          kills: arena.matchMode === 'CLASH_SQUAD' ? 0 : Number(r.kills || 0),
          roundsWon: Number(r.roundsWon || 0),
          deciderWinner: false,
          isForfeit: r.isForfeit,
        })),
      });
      setScoreMatch(null);
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed saving scores');
    } finally {
      setBusy(false);
    }
  };

  const handleQuickVerify = async (matchId: string) => {
    setBusy(true);
    try {
      await verifyArenaMatch(matchId);
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Verify failed');
    } finally {
      setBusy(false);
    }
  };

  const handleDispute = async (matchId: string) => {
    const reason = prompt('Enter reason for disputing this match:');
    if (!reason || !reason.trim()) return;
    setBusy(true);
    try {
      await flagMatchDispute(matchId, reason.trim());
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Dispute failed');
    } finally {
      setBusy(false);
    }
  };

  const handleForfeit = async (matchId: string, teamId: string, teamName: string) => {
    const reason = prompt(`Confirm forfeit for team "${teamName}"? Enter reason:`, 'No-show / rule violation');
    if (!reason || !reason.trim()) return;
    setBusy(true);
    try {
      await forfeitArenaMatchTeam(matchId, teamId, reason.trim());
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Forfeit failed');
    } finally {
      setBusy(false);
    }
  };

  const handleCompleteRound = async (roundId: string) => {
    setBusy(true);
    try {
      const prop = await completeArenaRound(roundId);
      setProposal(prop);
      setAdvancingIds(new Set(prop.advancingTeams.map((t) => t.arenaTeamId)));
      setEliminatedIds(new Set(prop.eliminatedTeams.map((t) => t.arenaTeamId)));
      setChampionOverrideId(prop.proposedChampionTeamId || '');
      setCompleteArenaFlag(prop.arenaCompletable);
      setOverrideReason('');
      await onRefreshArena();
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Complete round failed');
    } finally {
      setBusy(false);
    }
  };

  const toggleCandidateTeam = (teamId: string, moveToAdvance: boolean) => {
    setAdvancingIds((prev) => {
      const next = new Set(prev);
      if (moveToAdvance) next.add(teamId);
      else next.delete(teamId);
      return next;
    });
    setEliminatedIds((prev) => {
      const next = new Set(prev);
      if (moveToAdvance) next.delete(teamId);
      else next.add(teamId);
      return next;
    });
  };

  const handleConfirmAdvancement = async () => {
    if (!proposal) return;
    setBusy(true);
    try {
      await confirmArenaAdvancement(proposal.roundId, {
        advancingTeamIds: Array.from(advancingIds),
        eliminatedTeamIds: Array.from(eliminatedIds),
        championTeamId: championOverrideId || undefined,
        completeArena: completeArenaFlag,
        overrideReason: overrideReason.trim() || undefined,
      });
      setProposal(null);
      await onRefreshArena();
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed confirming advancement');
    } finally {
      setBusy(false);
    }
  };

  const handleConfirmRollback = async () => {
    if (!rollbackRound || !rollbackReason.trim()) return;
    setBusy(true);
    try {
      await rollbackArenaRound(rollbackRound.id, rollbackReason.trim());
      setRollbackRound(null);
      setRollbackReason('');
      await onRefreshArena();
      await loadWorkspace();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Rollback failed');
    } finally {
      setBusy(false);
    }
  };

  const showModeWizard =
    (arena.status === 'REGISTRATION_CLOSED' || arena.status === 'MODE_SELECTED') && rounds.length === 0;
  const canGenerateNext =
    arena.matchMode && (arena.status === 'MODE_SELECTED' || arena.status === 'ROUND_COMPLETED') && arena.activeTeamCount >= 2;
  const latestRound = rounds.length > 0 ? rounds[rounds.length - 1] : null;

  return (
    <div className="space-y-6">
      {/* Sub-navigation */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-borderColor pb-3">
        <div className="flex gap-2">
          <button
            onClick={() => setSubTab('rounds')}
            className={`px-3 py-1.5 rounded-lg text-xs font-bold flex items-center gap-1.5 cursor-pointer transition-all ${
              subTab === 'rounds' ? 'bg-primary text-black shadow-fire-sm' : 'bg-elevated text-textSecondary hover:text-white'
            }`}
          >
            <Shuffle size={14} /> Mode & Rounds ({rounds.length})
          </button>
          <button
            onClick={() => setSubTab('standings')}
            className={`px-3 py-1.5 rounded-lg text-xs font-bold flex items-center gap-1.5 cursor-pointer transition-all ${
              subTab === 'standings' ? 'bg-primary text-black shadow-fire-sm' : 'bg-elevated text-textSecondary hover:text-white'
            }`}
          >
            <Trophy size={14} /> Standings ({standings.length})
          </button>
          <button
            onClick={() => setSubTab('audit')}
            className={`px-3 py-1.5 rounded-lg text-xs font-bold flex items-center gap-1.5 cursor-pointer transition-all ${
              subTab === 'audit' ? 'bg-primary text-black shadow-fire-sm' : 'bg-elevated text-textSecondary hover:text-white'
            }`}
          >
            <History size={14} /> Audit Log ({auditLogs.length})
          </button>
        </div>

        <div className="flex items-center gap-2 text-xs">
          <span className="px-2.5 py-1 rounded bg-elevated border border-borderColor text-textSecondary">
            Active Pool: <strong className="text-white">{arena.activeTeamCount}</strong> / {arena.registeredTeamCount}
          </span>
          {arena.matchMode && (
            <span className="px-2.5 py-1 rounded bg-primary/15 border border-primary/30 text-primary font-bold">
              {arena.matchMode.replace('_', ' ')} • {arena.advancementType.replace('_', ' ')}
            </span>
          )}
        </div>
      </div>

      {/* Mode Selection Wizard (Post-Close, Pre-Round 1) */}
      {subTab === 'rounds' && showModeWizard && (
        <div className="glass-panel p-5 border border-primary/30 bg-primary/5 space-y-5">
          <div className="flex items-center justify-between gap-2">
            <div>
              <h4 className="text-base font-bold text-white flex items-center gap-2">
                <Sliders size={18} className="text-primary" /> Mode Selection & Round Preview Wizard
              </h4>
              <p className="text-xs text-textSecondary mt-0.5">
                Configure bracket format after registration closed ({arena.activeTeamCount} teams ready). Rules snapshot into every round.
              </p>
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 text-xs">
            <div>
              <label className="text-textSecondary font-bold block mb-1">Match Mode</label>
              <select
                value={wizardMode}
                onChange={(e) => setWizardMode(e.target.value as ArenaMatchMode)}
                className="input-field py-2 text-xs w-full"
              >
                <option value="FULL_MAP">Full Map (Battle Royale)</option>
                <option value="CLASH_SQUAD">Clash Squad (1v1 Pairs)</option>
              </select>
            </div>
            <div>
              <label className="text-textSecondary font-bold block mb-1">Advancement Type</label>
              <select
                value={wizardAdv}
                onChange={(e) => setWizardAdv(e.target.value as ArenaAdvancementType)}
                className="input-field py-2 text-xs w-full"
              >
                <option value="ELIMINATION">Elimination (Knockout)</option>
                <option value="POINT_BASED">Point-Based League</option>
              </select>
            </div>
            <div>
              <label className="text-textSecondary font-bold block mb-1">Shuffle Strategy</label>
              <select
                value={wizardStrategy}
                onChange={(e) => setWizardStrategy(e.target.value as ArenaShuffleStrategy)}
                className="input-field py-2 text-xs w-full"
              >
                <option value="RANDOM">Seeded Random (Repeat Minimizer)</option>
                <option value="STRENGTH_BALANCED">Strength Balanced (Snake / Swiss)</option>
              </select>
            </div>
            <div>
              <label className="text-textSecondary font-bold block mb-1">Rest Gap (mins)</label>
              <input
                type="number"
                min={0}
                value={wizardRestGap}
                onChange={(e) => setWizardRestGap(Number(e.target.value || 0))}
                className="input-field py-2 text-xs w-full"
              />
            </div>

            {wizardMode === 'FULL_MAP' && (
              <>
                <div>
                  <label className="text-textSecondary font-bold block mb-1">Lobby Size (Max)</label>
                  <input
                    type="number"
                    min={2}
                    value={wizardLobbySize}
                    onChange={(e) => setWizardLobbySize(Number(e.target.value || 13))}
                    className="input-field py-2 text-xs w-full"
                  />
                </div>
                {wizardAdv === 'ELIMINATION' && (
                  <>
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Final Lobby Cap</label>
                      <input
                        type="number"
                        min={2}
                        value={wizardFinalistCount}
                        onChange={(e) => setWizardFinalistCount(Number(e.target.value || 13))}
                        className="input-field py-2 text-xs w-full"
                      />
                    </div>
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Advance Top K / Lobby</label>
                      <input
                        type="number"
                        min={0}
                        placeholder="e.g. 6 (or leave blank)"
                        value={wizardRules.topKPerLobby ?? ''}
                        onChange={(e) =>
                          setWizardRules({ ...wizardRules, topKPerLobby: e.target.value ? Number(e.target.value) : null })
                        }
                        className="input-field py-2 text-xs w-full"
                      />
                    </div>
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Or Global Top N / %</label>
                      <div className="flex gap-1.5">
                        <input
                          type="number"
                          min={0}
                          placeholder="Top N"
                          value={wizardRules.advanceTopN ?? ''}
                          onChange={(e) =>
                            setWizardRules({ ...wizardRules, advanceTopN: e.target.value ? Number(e.target.value) : null })
                          }
                          className="input-field py-2 text-xs w-1/2"
                        />
                        <input
                          type="number"
                          min={0}
                          max={100}
                          placeholder="%"
                          value={wizardRules.advancePercentage ?? ''}
                          onChange={(e) =>
                            setWizardRules({
                              ...wizardRules,
                              advancePercentage: e.target.value ? Number(e.target.value) : null,
                            })
                          }
                          className="input-field py-2 text-xs w-1/2"
                        />
                      </div>
                    </div>
                  </>
                )}
              </>
            )}

            {wizardAdv === 'POINT_BASED' && (
              <>
                <div>
                  <label className="text-textSecondary font-bold block mb-1">Matches / Team</label>
                  <input
                    type="number"
                    min={1}
                    value={wizardMatchesPerTeam}
                    onChange={(e) => setWizardMatchesPerTeam(Number(e.target.value || 1))}
                    className="input-field py-2 text-xs w-full"
                  />
                </div>
                <div>
                  <label className="text-textSecondary font-bold block mb-1">Total League Rounds</label>
                  <input
                    type="number"
                    min={1}
                    placeholder="Same as matches"
                    value={wizardTotalRounds}
                    onChange={(e) => setWizardTotalRounds(e.target.value)}
                    className="input-field py-2 text-xs w-full"
                  />
                </div>
              </>
            )}

            {wizardMode === 'CLASH_SQUAD' && (
              <>
                {wizardAdv === 'POINT_BASED' ? (
                  <>
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">CS Win Points (8R Fixed)</label>
                      <input
                        type="number"
                        step="0.5"
                        min={0}
                        value={wizardScoring.csWinPoints}
                        onChange={(e) => setWizardScoring({ ...wizardScoring, csWinPoints: Number(e.target.value) })}
                        className="input-field py-2 text-xs w-full"
                        title="Win Points (Loss: 0-3R=0, 4R=0.2, 5R=0.3, 6R=0.4, 7R=0.5)"
                      />
                    </div>
                    <div className="sm:col-span-2 lg:col-span-4 flex flex-wrap items-center gap-4 pt-1">
                      <label className="flex items-center gap-2 text-gold font-bold cursor-pointer">
                        <input
                          type="checkbox"
                          checked={Boolean(wizardRules.playoffsEnabled)}
                          onChange={(e) =>
                            setWizardRules({
                              ...wizardRules,
                              playoffsEnabled: e.target.checked,
                              tieBreakerMode: wizardRules.tieBreakerMode || 'STATS_FIRST',
                            })
                          }
                        />
                        Enable Top-4 Playoff Bracket after League Rounds
                      </label>
                      {Boolean(wizardRules.playoffsEnabled) && (
                        <select
                          value={wizardRules.tieBreakerMode || 'STATS_FIRST'}
                          onChange={(e) => setWizardRules({ ...wizardRules, tieBreakerMode: e.target.value })}
                          className="input-field py-1.5 px-2 text-xs"
                        >
                          <option value="STATS_FIRST">Tie-Breaker: Stats First (RD → H2H)</option>
                          <option value="MATCH_ON_POINTS_TIE">Tie-Breaker: Match on Points+Booyahs Tie</option>
                        </select>
                      )}
                    </div>
                  </>
                ) : (
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">CS Win / Close Loss Pts</label>
                    <div className="flex gap-1.5">
                      <input
                        type="number"
                        step="0.5"
                        value={wizardScoring.csWinPoints}
                        onChange={(e) => setWizardScoring({ ...wizardScoring, csWinPoints: Number(e.target.value) })}
                        className="input-field py-2 text-xs w-1/2"
                        title="Win Points"
                      />
                      <input
                        type="number"
                        step="0.5"
                        value={wizardScoring.csCloseLossPoints}
                        onChange={(e) =>
                          setWizardScoring({ ...wizardScoring, csCloseLossPoints: Number(e.target.value) })
                        }
                        className="input-field py-2 text-xs w-1/2"
                        title={`Close loss (>=${wizardScoring.csCloseLossMinRounds} rounds) points`}
                      />
                    </div>
                  </div>
                )}
              </>
            )}
          </div>

          {/* Live Calculator Preview Strip */}
          {preview && (
            <div className="bg-surfaceHighlight/80 border border-borderColor rounded-xl p-4 space-y-2">
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
                <div>
                  <span className="text-textSecondary block">Est. Rounds</span>
                  <strong className="text-white text-base">{preview.suggestedRounds}</strong>
                </div>
                <div>
                  <span className="text-textSecondary block">Rooms / Round</span>
                  <strong className="text-primary text-base">{preview.lobbiesPerRound}</strong>
                </div>
                <div>
                  <span className="text-textSecondary block">Room Sizes</span>
                  <strong className="text-white text-sm">[{preview.lobbySizesPreview.join(', ')}]</strong>
                </div>
                <div>
                  <span className="text-textSecondary block">Est. Duration</span>
                  <strong className="text-gold text-base">~{preview.estimatedDurationMinutes} mins</strong>
                </div>
              </div>
              {preview.warnings.length > 0 && (
                <div className="space-y-1 pt-2 border-t border-borderColor/60">
                  {preview.warnings.map((w) => (
                    <p key={w} className="text-[11px] text-amber-400 flex items-center gap-1.5">
                      <AlertTriangle size={12} className="shrink-0" /> {w}
                    </p>
                  ))}
                </div>
              )}
            </div>
          )}

          <div className="flex justify-end">
            <button onClick={handleConfirmMode} disabled={busy} className="btn-primary py-2 px-5 text-xs font-bold flex items-center gap-2">
              <CheckCircle size={15} /> {arena.status === 'MODE_SELECTED' ? 'Update Selected Mode' : 'Confirm Mode & Unlock Round 1'}
            </button>
          </div>
        </div>
      )}

      {/* Top-4 Playoff Bracket & Ongoing League Toggle */}
      {subTab === 'rounds' &&
        arena.matchMode === 'CLASH_SQUAD' &&
        arena.advancementType === 'POINT_BASED' &&
        arena.status !== 'ARENA_COMPLETED' &&
        arena.status !== 'CANCELLED' &&
        arena.registeredTeamCount >= 4 &&
        !arena.playoffBracket?.enabled && (
          <div className="glass-panel p-4 border border-gold/30 bg-gold/5 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h4 className="text-xs sm:text-sm font-bold text-gold flex items-center gap-1.5">
                <Trophy size={15} /> Top-4 Playoff Bracket & Tie-Breaker Available
              </h4>
              <p className="text-[11px] text-textSecondary mt-0.5">
                Enable #1 vs #2 (Q1), #3 vs #4 (Elim), WT1 vs WT2, Semi-Final, and Grand Final after your League rounds complete.
              </p>
            </div>
            <button
              onClick={() => handleConfigurePlayoffs(true, 'STATS_FIRST')}
              disabled={busy}
              className="btn-secondary border-gold/50 text-gold hover:bg-gold/15 py-2 px-4 text-xs font-bold cursor-pointer"
            >
              Enable Top-4 Playoffs
            </button>
          </div>
        )}

      {subTab === 'rounds' && arena.playoffBracket?.enabled && (
        <div className="space-y-3">
          <ArenaPlayoffBracket bracket={arena.playoffBracket} />
          {arena.status !== 'ARENA_COMPLETED' &&
            arena.status !== 'CANCELLED' &&
            (arena.playoffBracket.stage === 'LEAGUE' || arena.playoffBracket.stage === 'TIE_BREAKER') && (
              <div className="flex flex-wrap items-center justify-end gap-2 text-xs">
                <span className="text-textSecondary font-semibold">Cutoff Policy:</span>
                <select
                  disabled={busy}
                  value={arena.playoffBracket.tieBreakerMode || 'STATS_FIRST'}
                  onChange={(e) =>
                    handleConfigurePlayoffs(
                      true,
                      e.target.value === 'MATCH_ON_POINTS_TIE' ? 'MATCH_ON_POINTS_TIE' : 'STATS_FIRST'
                    )
                  }
                  className="input-field py-1 px-2.5 text-xs"
                >
                  <option value="STATS_FIRST">Stats First (RD → H2H; match only if deadlocked)</option>
                  <option value="MATCH_ON_POINTS_TIE">Sudden-Death Match on #2/#3 or #4/#5 Points+Booyahs Tie</option>
                </select>
              </div>
            )}
        </div>
      )}

      {/* Generate Next Round Bar */}
      {subTab === 'rounds' && canGenerateNext && (
        <div className="glass-panel p-4 border border-emerald-500/30 bg-emerald-500/5 flex flex-wrap items-center justify-between gap-3">
          <div>
            <h4 className="text-sm font-bold text-white flex items-center gap-2">
              <Play size={15} className="text-emerald-400" />
              {arena.playoffBracket?.enabled
                ? arena.playoffBracket.stage === 'TIE_BREAKER'
                  ? `Ready to Generate Cutoff Tie-Breaker (Round ${rounds.length + 1})`
                  : arena.playoffBracket.stage === 'TOP4_READY'
                  ? `Ready to Start Playoff Stage 1: #1 vs #2 & #3 vs #4 (Round ${rounds.length + 1})`
                  : arena.playoffBracket.stage === 'STAGE_1'
                  ? `Ready to Start Waiting Match: WT1 vs WT2 (Round ${rounds.length + 1})`
                  : arena.playoffBracket.stage === 'STAGE_2_WAITING'
                  ? `Ready to Start Playoff Semi-Final (Round ${rounds.length + 1})`
                  : arena.playoffBracket.stage === 'STAGE_3_SEMI'
                  ? `Ready to Start Grand Final (Round ${rounds.length + 1})`
                  : `Ready to Generate Round ${rounds.length + 1}`
                : `Ready to Generate Round ${rounds.length + 1}`}
            </h4>
            <p className="text-xs text-textSecondary">
              Uses {arena.shuffleStrategy === 'STRENGTH_BALANCED' ? 'Strength-Balanced seeding' : '500-plan seeded Fisher-Yates'} with opponent-repeat minimization.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {arena.playoffBracket?.enabled &&
              arena.playoffBracket.hasCutoffPointsTie &&
              (arena.playoffBracket.stage === 'LEAGUE' || arena.playoffBracket.stage === 'TIE_BREAKER') && (
                <button
                  onClick={() => handleGenerateRound(true)}
                  disabled={busy}
                  className="btn-secondary border-amber-500/40 text-amber-300 py-2 px-3.5 text-xs font-bold flex items-center gap-1.5 cursor-pointer"
                >
                  <AlertTriangle size={14} /> Launch Cutoff Tie-Breaker Match
                </button>
              )}
            <input
              type="text"
              placeholder="Optional Seed (auto)"
              value={customSeed}
              onChange={(e) => setCustomSeed(e.target.value)}
              className="input-field py-1.5 px-3 text-xs w-36"
            />
            <button onClick={() => handleGenerateRound(false)} disabled={busy} className="btn-primary py-2 px-4 text-xs font-bold flex items-center gap-1.5">
              <Shuffle size={14} /> Shuffle & Start Round {rounds.length + 1}
            </button>
          </div>
        </div>
      )}

      {/* Rounds & Lobbies List */}
      {subTab === 'rounds' && (
        <div className="space-y-3">
          {rounds.length === 0 ? (
            <div className="glass-panel p-8 text-center text-textSecondary text-sm">
              {arena.status === 'REGISTRATION_OPEN' || arena.status === 'DRAFT'
                ? 'Close registration first to run the Mode Selection Wizard and generate Round 1.'
                : 'No rounds generated yet.'}
            </div>
          ) : (
            [...rounds].reverse().map((round) => {
              const isLatest = latestRound?.id === round.id;
              const verifiedCount = round.matches.filter((m) => m.status === 'VERIFIED').length;
              const isRoundExpanded = Boolean(expandedRounds[round.id]);
              return (
                <div
                  key={round.id}
                  className={`glass-panel p-4 sm:p-5 border border-borderColor ${isRoundExpanded ? 'space-y-4' : ''}`}
                >
                  <div
                    className={`flex flex-wrap items-center justify-between gap-3 ${
                      isRoundExpanded ? 'border-b border-borderColor pb-3' : ''
                    }`}
                  >
                    <div className="flex flex-wrap items-center gap-2.5">
                      <span className="px-2.5 py-1 rounded bg-primary/20 text-primary font-extrabold text-xs">
                        ROUND {round.roundNo}
                      </span>
                      {round.finalLobby && (
                        <span className="px-2.5 py-1 rounded bg-gold/20 text-gold border border-gold/40 font-extrabold text-[11px]">
                          ★ GRAND FINAL LOBBY
                        </span>
                      )}
                      <span
                        className={`px-2 py-0.5 rounded text-[10px] font-bold uppercase ${
                          round.status === 'COMPLETED'
                            ? 'bg-emerald-500/20 text-emerald-400'
                            : 'bg-amber-500/20 text-amber-400'
                        }`}
                      >
                        {round.status} ({verifiedCount}/{round.matches.length} Verified)
                      </span>
                      <span className="text-[11px] font-mono text-textSecondary">Seed: {round.shuffleSeed}</span>
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      {round.status === 'IN_PROGRESS' && (
                        <button
                          onClick={() => handleCompleteRound(round.id)}
                          disabled={busy || verifiedCount < round.matches.length}
                          className="btn-primary py-1.5 px-3 text-xs font-bold disabled:opacity-40 flex items-center gap-1"
                        >
                          <CheckCircle size={13} /> Complete Round {round.roundNo}
                        </button>
                      )}
                      {round.status === 'COMPLETED' && arena.status === 'ROUND_COMPLETED' && isLatest && (
                        <button
                          onClick={() => handleCompleteRound(round.id)}
                          disabled={busy}
                          className="btn-secondary py-1.5 px-3 text-xs font-bold flex items-center gap-1"
                        >
                          <Award size={13} /> Review / Confirm Advancement
                        </button>
                      )}
                      {isLatest && (
                        <button
                          onClick={() => setRollbackRound(round)}
                          disabled={busy}
                          className="px-2.5 py-1.5 rounded bg-secondary/15 border border-secondary/30 text-secondary hover:bg-secondary/25 text-xs font-bold flex items-center gap-1 cursor-pointer"
                        >
                          <RotateCcw size={13} /> Rollback Round
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => toggleRoundDetails(round.id)}
                        className="px-2.5 py-1.5 rounded bg-elevated hover:bg-card border border-borderColor text-xs font-semibold text-white flex items-center gap-1 cursor-pointer"
                      >
                        {isRoundExpanded ? <ChevronUp size={13} /> : <ChevronDown size={13} />}
                        {isRoundExpanded ? 'Hide Details' : 'Details'}
                      </button>
                    </div>
                  </div>

                  {/* Matches Grid */}
                  {isRoundExpanded && (() => {
                    const { slice: pagedMatches, currentPage: safeMPage } = paginateItems(
                      round.matches,
                      matchPages[round.id] || 1,
                      8
                    );
                    return (
                      <>
                        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                          {pagedMatches.map((m) => {
                            const isExpanded = Boolean(expandedMatches[m.id]);
                            return (
                              <div key={m.id} className="bg-surfaceHighlight/60 border border-borderColor rounded-xl p-4 space-y-3">
                                <div className="flex flex-wrap items-center justify-between gap-2">
                                  <div className="flex items-center gap-2">
                                    <span className="text-xs font-bold text-white">Lobby #{m.lobbyNo}</span>
                                    <span className="px-2 py-0.5 rounded bg-elevated border border-borderColor/60 text-[10px] font-semibold text-textSecondary">
                                      {m.participants.length} Teams
                                    </span>
                                    {m.matchKind !== 'REGULAR' && (
                                      <span
                                        className={`px-2 py-0.5 rounded text-[10px] font-extrabold ${
                                          m.matchKind === 'FILLER'
                                            ? 'bg-sky-500/20 text-sky-400 border border-sky-500/30'
                                            : m.matchKind === 'GRAND_FINAL'
                                            ? 'bg-gold/20 text-gold border border-gold/40'
                                            : m.matchKind === 'TIE_BREAKER'
                                            ? 'bg-amber-500/20 text-amber-300 border border-amber-500/30'
                                            : 'bg-purple-500/20 text-purple-300 border border-purple-500/30'
                                        }`}
                                      >
                                        {formatArenaMatchKindLabel(m.matchKind, m.countsForTeamName)}
                                      </span>
                                    )}
                                  </div>
                                  <span
                                    className={`px-2 py-0.5 rounded text-[10px] font-bold ${
                                      m.status === 'VERIFIED'
                                        ? 'bg-emerald-500/20 text-emerald-400'
                                        : m.status === 'DISPUTED'
                                        ? 'bg-secondary/20 text-secondary'
                                        : 'bg-elevated text-textSecondary'
                                    }`}
                                  >
                                    {m.status}
                                  </span>
                                </div>

                                {m.disputeReason && (
                                  <div className="text-xs bg-secondary/15 border border-secondary/30 text-secondary px-3 py-1.5 rounded flex items-center gap-1.5">
                                    <ShieldAlert size={13} /> Dispute: {m.disputeReason}
                                  </div>
                                )}

                                <div className="text-xs bg-elevated/70 border border-borderColor/60 rounded-lg px-3 py-2 flex flex-wrap items-center justify-between gap-2">
                                  <div className="flex flex-wrap items-center gap-3">
                                    <span className="text-textSecondary">
                                      Room ID:{' '}
                                      <strong className="font-mono text-white inline-block min-w-[56px] border-b border-borderColor/70 pb-0.5">
                                        {m.roomId || ''}
                                      </strong>
                                    </span>
                                    <span className="text-textSecondary">
                                      Pass:{' '}
                                      <strong className="font-mono text-white inline-block min-w-[44px] border-b border-borderColor/70 pb-0.5">
                                        {m.roomPassword || ''}
                                      </strong>
                                    </span>
                                  </div>
                                  {m.isSchedulePublished && m.scheduledAt ? (
                                    <span className="text-[11px] font-semibold text-primary">
                                      Starts: {formatArenaDateTime(m.scheduledAt)}
                                    </span>
                                  ) : (
                                    <span className="text-[11px] text-textSecondary">Not scheduled yet</span>
                                  )}
                                </div>

                                {/* Participant Slots & Scores — Revealed only when Admin clicks Details */}
                                {isExpanded && (
                                  <div className="space-y-1.5 max-h-48 overflow-y-auto custom-scrollbar pr-1 pt-1 border-t border-borderColor/40">
                                    {m.participants.map((p) => {
                                      const res = m.results.find((r) => r.arenaTeamId === p.arenaTeamId);
                                      const isWinner = m.winnerId === p.arenaTeamId;
                                      return (
                                        <div
                                          key={p.arenaTeamId}
                                          className={`flex items-center justify-between px-2.5 py-1.5 rounded text-xs ${
                                            isWinner ? 'bg-gold/15 border border-gold/40' : 'bg-card/80 border border-borderColor/50'
                                          }`}
                                        >
                                          <div className="flex items-center gap-2 min-w-0">
                                            <span className="text-[10px] font-mono text-textSecondary w-5">#{p.slotNo}</span>
                                            <span className="font-semibold text-white truncate">{p.teamName}</span>
                                            {isWinner && <Trophy size={12} className="text-gold shrink-0" />}
                                            {res?.isForfeit && <span className="text-[10px] text-secondary font-bold">FF</span>}
                                          </div>
                                          <div className="flex items-center gap-2.5 text-[11px] shrink-0">
                                            {res ? (
                                              <>
                                                {arena.matchMode === 'CLASH_SQUAD' ? (
                                                  <span className="text-textSecondary">{res.roundsWon}R</span>
                                                ) : (
                                                  <>
                                                    <span className="text-textSecondary">P{res.placement ?? '-'}</span>
                                                    <span className="text-textSecondary">{res.kills}K</span>
                                                  </>
                                                )}
                                                {isLeagueMatchKind(m.matchKind) ? (
                                                  <span className={`font-bold ${res.countsForStandings ? 'text-primary' : 'text-textSecondary line-through'}`}>
                                                    {res.points} pts
                                                  </span>
                                                ) : (
                                                  <span className={`font-bold ${isWinner ? 'text-gold' : 'text-textSecondary'}`}>
                                                    {isWinner ? 'ADVANCES' : 'EXITS / WT'}
                                                  </span>
                                                )}
                                              </>
                                            ) : (
                                              round.status === 'IN_PROGRESS' && (
                                                <button
                                                  onClick={() => handleForfeit(m.id, p.arenaTeamId, p.teamName)}
                                                  className="text-[10px] text-secondary hover:underline cursor-pointer flex items-center gap-0.5"
                                                  title="Mark Forfeit"
                                                >
                                                  <Ban size={10} /> Forfeit
                                                </button>
                                              )
                                            )}
                                          </div>
                                        </div>
                                      );
                                    })}
                                  </div>
                                )}

                                {/* Match Action Buttons */}
                                <div className="flex flex-wrap gap-2 pt-2 border-t border-borderColor/60">
                                  <button
                                    type="button"
                                    onClick={() => toggleMatchDetails(m.id)}
                                    className="px-2.5 py-1 rounded bg-elevated hover:bg-card border border-borderColor text-xs font-semibold text-white flex items-center gap-1 cursor-pointer"
                                  >
                                    {isExpanded ? <ChevronUp size={12} /> : <ChevronDown size={12} />}
                                    {isExpanded ? 'Hide Details' : 'Details'}
                                  </button>
                                  <button
                                    onClick={() => openRoomDialog(m)}
                                    className="px-2.5 py-1 rounded bg-elevated hover:bg-card border border-borderColor text-xs font-semibold text-white flex items-center gap-1 cursor-pointer"
                                  >
                                    <Key size={12} /> Schedule / Room
                                  </button>
                                  {round.status === 'IN_PROGRESS' && (
                                    <>
                                      <button
                                        onClick={() => openScoreDialog(m)}
                                        className="px-2.5 py-1 rounded bg-primary/20 hover:bg-primary/30 border border-primary/40 text-xs font-bold text-primary cursor-pointer"
                                      >
                                        {m.results.length > 0 ? 'Edit Scores' : 'Enter Scores'}
                                      </button>
                                      {m.results.length > 0 && m.status !== 'VERIFIED' && (
                                        <button
                                          onClick={() => handleQuickVerify(m.id)}
                                          className="px-2.5 py-1 rounded bg-emerald-500/20 border border-emerald-500/40 text-emerald-400 text-xs font-bold cursor-pointer"
                                        >
                                          Verify
                                        </button>
                                      )}
                                      {m.status !== 'DISPUTED' && (
                                        <button
                                          onClick={() => handleDispute(m.id)}
                                          className="px-2.5 py-1 rounded bg-secondary/15 border border-secondary/30 text-secondary text-xs font-semibold cursor-pointer flex items-center gap-1"
                                        >
                                          <Flag size={11} /> Dispute
                                        </button>
                                      )}
                                    </>
                                  )}
                                </div>
                              </div>
                            );
                          })}
                        </div>
                        <Pagination
                          currentPage={safeMPage}
                          totalItems={round.matches.length}
                          pageSize={8}
                          onPageChange={(next) => setMatchPages((prev) => ({ ...prev, [round.id]: next }))}
                        />
                      </>
                    );
                  })()}
                </div>
              );
            })
          )}
        </div>
      )}

      {/* Standings Tab */}
      {subTab === 'standings' && (
        <div className="glass-panel p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex gap-2">
              {(['OVERALL', 'REMAINING', 'ROUND'] as const).map((v) => (
                <button
                  key={v}
                  onClick={() => setStandingsView(v)}
                  className={`px-3 py-1.5 rounded text-xs font-bold cursor-pointer ${
                    standingsView === v ? 'bg-primary text-black' : 'bg-elevated text-textSecondary hover:text-white'
                  }`}
                >
                  {v === 'OVERALL' ? 'Overall' : v === 'REMAINING' ? 'Remaining Active' : 'Per Round'}
                </button>
              ))}
              {standingsView === 'ROUND' && rounds.length > 0 && (
                <select
                  value={standingsRoundNo}
                  onChange={(e) => setStandingsRoundNo(Number(e.target.value))}
                  className="input-field py-1 px-2 text-xs"
                >
                  {rounds.map((r) => (
                    <option key={r.id} value={r.roundNo}>
                      Round {r.roundNo}
                    </option>
                  ))}
                </select>
              )}
            </div>
          </div>

          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-borderColor text-textSecondary uppercase">
                  <th className="py-2.5 px-3">#</th>
                  <th className="py-2.5 px-3">Team</th>
                  <th className="py-2.5 px-3">Status</th>
                  <th className="py-2.5 px-3">Played</th>
                  <th className="py-2.5 px-3">Booyahs</th>
                  {arena.matchMode === 'CLASH_SQUAD' ? (
                    <th className="py-2.5 px-3">RD</th>
                  ) : (
                    <th className="py-2.5 px-3">Kills</th>
                  )}
                  <th className="py-2.5 px-3 text-right">Points</th>
                </tr>
              </thead>
              <tbody>
                {paginateItems(standings, standingsPage, 15).slice.map((s) => (
                  <tr key={s.arenaTeamId} className="border-b border-borderColor/40 hover:bg-surfaceHighlight/40">
                    <td className="py-2.5 px-3 font-bold text-gold">#{s.teamRank ?? '-'}</td>
                    <td className="py-2.5 px-3 font-semibold text-white">{s.teamName}</td>
                    <td className="py-2.5 px-3">
                      <span
                        className={`px-2 py-0.5 rounded text-[10px] font-bold ${
                          s.teamStatus === 'CHAMPION'
                            ? 'bg-gold/25 text-gold'
                            : s.teamStatus === 'ELIMINATED'
                            ? 'bg-secondary/20 text-secondary'
                            : 'bg-emerald-500/20 text-emerald-400'
                        }`}
                      >
                        {s.teamStatus}
                        {s.eliminatedInRound ? ` (R${s.eliminatedInRound})` : ''}
                      </span>
                    </td>
                    <td className="py-2.5 px-3 text-textSecondary">{s.matchesPlayed}</td>
                    <td className="py-2.5 px-3 text-gold font-bold">{s.booyahs}</td>
                    {arena.matchMode === 'CLASH_SQUAD' ? (
                      <td className={`py-2.5 px-3 font-mono font-bold ${s.roundDiff > 0 ? 'text-emerald-400' : s.roundDiff < 0 ? 'text-secondary' : 'text-textSecondary'}`}>
                        {s.roundDiff > 0 ? `+${s.roundDiff}` : s.roundDiff}
                      </td>
                    ) : (
                      <td className="py-2.5 px-3 text-white">{s.kills}</td>
                    )}
                    <td className="py-2.5 px-3 text-right font-extrabold text-primary">{s.totalPoints}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination
            currentPage={paginateItems(standings, standingsPage, 15).currentPage}
            totalItems={standings.length}
            pageSize={15}
            onPageChange={setStandingsPage}
          />
        </div>
      )}

      {/* Audit Log Tab */}
      {subTab === 'audit' && (
        <div className="glass-panel p-5 space-y-3">
          {auditLogs.length === 0 ? (
            <p className="text-xs text-textSecondary">No audit log entries recorded yet.</p>
          ) : (
            <>
              {paginateItems(auditLogs, auditPage, 10).slice.map((log) => (
                <div key={log.id} className="p-3 rounded-lg bg-surfaceHighlight/60 border border-borderColor/60 text-xs space-y-1">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="font-bold text-primary">{log.action}</span>
                    <span className="text-[11px] text-textSecondary">
                      {log.actorEmail} • {new Date(log.createdAt).toLocaleString()}
                    </span>
                  </div>
                  {log.reason && <p className="text-amber-300">Reason: {log.reason}</p>}
                  {log.afterJson && (
                    <p className="font-mono text-[11px] text-textSecondary break-all">{log.afterJson}</p>
                  )}
                </div>
              ))}
              <Pagination
                currentPage={paginateItems(auditLogs, auditPage, 10).currentPage}
                totalItems={auditLogs.length}
                pageSize={10}
                onPageChange={setAuditPage}
              />
            </>
          )}
        </div>
      )}

      {/* Room Credentials Modal */}
      {roomMatch && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <div className="glass-panel max-w-md w-full p-6 space-y-4 border border-primary/40">
            <div className="flex items-center justify-between">
              <h4 className="font-bold text-white">Schedule &amp; Room — Lobby #{roomMatch.lobbyNo}</h4>
              <button onClick={() => setRoomMatch(null)} className="text-textSecondary hover:text-white cursor-pointer">
                <X size={18} />
              </button>
            </div>
            <div className="space-y-3 text-xs">
              <div>
                <label className="text-textSecondary font-bold block mb-1">Match Start Date &amp; Time</label>
                <input
                  type="datetime-local"
                  value={roomTimeInput}
                  onChange={(e) => setRoomTimeInput(e.target.value)}
                  className="input-field w-full"
                />
                <span className="text-[10px] text-textSecondary mt-1 block">
                  You can schedule now and add Room ID &amp; Password later before match start.
                </span>
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">Room ID (Optional until match time)</label>
                <input
                  value={roomIdInput}
                  onChange={(e) => setRoomIdInput(e.target.value)}
                  placeholder="Leave blank if sharing later"
                  className="input-field w-full"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">Password (Optional)</label>
                <input
                  value={roomPwdInput}
                  onChange={(e) => setRoomPwdInput(e.target.value)}
                  placeholder="Leave blank if sharing later"
                  className="input-field w-full"
                />
              </div>
            </div>
            <div className="flex justify-end gap-2">
              <button onClick={() => setRoomMatch(null)} className="btn-secondary py-2 px-4 text-xs">Cancel</button>
              <button onClick={handleSaveRoom} disabled={busy} className="btn-primary py-2 px-4 text-xs font-bold">
                Save Schedule / Room
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Match Score Submission Modal */}
      {scoreMatch && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <div className="glass-panel max-w-2xl w-full p-6 space-y-4 border border-primary/40 max-h-[90vh] overflow-y-auto">
            <div className="flex items-center justify-between">
              <div>
                <h4 className="font-bold text-white">
                  Enter Match Results — Round {scoreMatch.roundNo} Lobby #{scoreMatch.lobbyNo}
                </h4>
                {arena.matchMode === 'CLASH_SQUAD' && arena.advancementType === 'POINT_BASED' && (
                  <p className="text-[11px] text-textSecondary mt-0.5">
                    Target: 8 Rounds • Win: {arena.scoringConfig?.csWinPoints ?? 2} pts • Loss: 0–3R→0, 4R→0.2, 5R→0.3, 6R→0.4, 7R→0.5 pts
                  </p>
                )}
              </div>
              <button onClick={() => setScoreMatch(null)} className="text-textSecondary hover:text-white cursor-pointer">
                <X size={18} />
              </button>
            </div>
            <div className="space-y-2.5 text-xs">
              {scoreRows.map((row, idx) => (
                <div key={row.arenaTeamId} className="grid grid-cols-12 gap-2 items-center bg-surfaceHighlight/60 p-2.5 rounded-lg border border-borderColor/60">
                  <div className={`${arena.matchMode === 'CLASH_SQUAD' ? 'col-span-7' : 'col-span-4'} font-bold text-white truncate`}>
                    {row.teamName}
                  </div>
                  {arena.matchMode === 'CLASH_SQUAD' ? (
                    <div className="col-span-6 sm:col-span-5">
                      <label className="text-[10px] text-textSecondary block">Rounds Won</label>
                      <input
                        type="number"
                        min={0}
                        max={arena.advancementType === 'POINT_BASED' ? 8 : 15}
                        value={row.roundsWon}
                        onChange={(e) => {
                          const next = [...scoreRows];
                          next[idx] = { ...row, roundsWon: e.target.value };
                          setScoreRows(next);
                        }}
                        className="input-field py-1.5 px-2.5 text-xs w-full"
                      />
                    </div>
                  ) : (
                    <>
                      <div className="col-span-3">
                        <label className="text-[10px] text-textSecondary block">Placement</label>
                        <input
                          type="number"
                          min={1}
                          value={row.placement}
                          onChange={(e) => {
                            const next = [...scoreRows];
                            next[idx] = { ...row, placement: e.target.value };
                            setScoreRows(next);
                          }}
                          className="input-field py-1 px-2 text-xs w-full"
                        />
                      </div>
                      <div className="col-span-3">
                        <label className="text-[10px] text-textSecondary block">Kills</label>
                        <input
                          type="number"
                          min={0}
                          value={row.kills}
                          onChange={(e) => {
                            const next = [...scoreRows];
                            next[idx] = { ...row, kills: e.target.value };
                            setScoreRows(next);
                          }}
                          className="input-field py-1 px-2 text-xs w-full"
                        />
                      </div>
                      <div className="col-span-2 flex items-center pt-3">
                        <label className="flex items-center gap-1 cursor-pointer text-[11px] text-secondary">
                          <input
                            type="checkbox"
                            checked={row.isForfeit}
                            onChange={(e) => {
                              const next = [...scoreRows];
                              next[idx] = { ...row, isForfeit: e.target.checked };
                              setScoreRows(next);
                            }}
                          />
                          FF
                        </label>
                      </div>
                    </>
                  )}
                </div>
              ))}
              <div>
                <label className="text-textSecondary font-bold block mb-1">Edit / Audit Note (Optional)</label>
                <input
                  value={scoreEditReason}
                  onChange={(e) => setScoreEditReason(e.target.value)}
                  placeholder="e.g., Official room screenshot verified"
                  className="input-field w-full text-xs"
                />
              </div>
            </div>
            <div className="flex justify-end gap-2">
              <button onClick={() => setScoreMatch(null)} className="btn-secondary py-2 px-4 text-xs">Cancel</button>
              <button onClick={handleSaveScores} disabled={busy} className="btn-primary py-2 px-4 text-xs font-bold">
                Save & Verify Standings
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Advancement & Elimination Confirmation Modal */}
      {proposal && (
        <div className="fixed inset-0 bg-black/85 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <div className="glass-panel max-w-3xl w-full p-6 space-y-4 border border-gold/40 max-h-[90vh] overflow-y-auto">
            <div className="flex items-center justify-between">
              <div>
                <h4 className="font-bold text-white text-lg">
                  Confirm Advancement — Round {proposal.roundNo}
                </h4>
                <p className="text-xs text-textSecondary">{proposal.summary}</p>
              </div>
              <button onClick={() => setProposal(null)} className="text-textSecondary hover:text-white cursor-pointer">
                <X size={18} />
              </button>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
              <div className="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/30 space-y-2">
                <h5 className="font-bold text-emerald-400">Advancing ({advancingIds.size})</h5>
                {[...proposal.advancingTeams, ...proposal.eliminatedTeams]
                  .filter((t) => advancingIds.has(t.arenaTeamId))
                  .map((t) => (
                    <div key={t.arenaTeamId} className="flex items-center justify-between gap-2 bg-card/80 px-2.5 py-1.5 rounded">
                      <div className="min-w-0">
                        <span className="font-semibold text-white">{t.teamName}</span>{' '}
                        <span className="text-textSecondary">({t.totalPoints} pts)</span>
                        {t.reason && <div className="text-[10px] text-emerald-300/80 truncate">{t.reason}</div>}
                      </div>
                      <button
                        onClick={() => toggleCandidateTeam(t.arenaTeamId, false)}
                        className="text-secondary hover:underline cursor-pointer shrink-0"
                      >
                        Eliminate
                      </button>
                    </div>
                  ))}
              </div>
              <div className="p-3 rounded-xl bg-secondary/10 border border-secondary/30 space-y-2">
                <h5 className="font-bold text-secondary">Eliminated ({eliminatedIds.size})</h5>
                {[...proposal.advancingTeams, ...proposal.eliminatedTeams]
                  .filter((t) => eliminatedIds.has(t.arenaTeamId))
                  .map((t) => (
                    <div key={t.arenaTeamId} className="flex items-center justify-between gap-2 bg-card/80 px-2.5 py-1.5 rounded">
                      <div className="min-w-0">
                        <span className="font-semibold text-white">{t.teamName}</span>{' '}
                        <span className="text-textSecondary">({t.totalPoints} pts)</span>
                        {t.reason && <div className="text-[10px] text-secondary/80 truncate">{t.reason}</div>}
                      </div>
                      <button
                        onClick={() => toggleCandidateTeam(t.arenaTeamId, true)}
                        className="text-emerald-400 hover:underline cursor-pointer shrink-0"
                      >
                        Advance
                      </button>
                    </div>
                  ))}
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
              <label className="flex items-center gap-2 text-gold font-bold cursor-pointer">
                <input
                  type="checkbox"
                  checked={completeArenaFlag}
                  onChange={(e) => setCompleteArenaFlag(e.target.checked)}
                />
                Complete Arena & Crown Champion now
              </label>
              {completeArenaFlag && (
                <select
                  value={championOverrideId}
                  onChange={(e) => setChampionOverrideId(e.target.value)}
                  className="input-field py-1.5 px-2 text-xs"
                >
                  <option value="">Auto Champion (#1 Standing)</option>
                  {[...proposal.advancingTeams, ...proposal.eliminatedTeams].map((t) => (
                    <option key={t.arenaTeamId} value={t.arenaTeamId}>
                      Champion: {t.teamName}
                    </option>
                  ))}
                </select>
              )}
            </div>

            {completeArenaFlag && (
              <div className="p-3 rounded-lg bg-gold/10 border border-gold/30 text-xs text-gold space-y-1">
                <div className="font-bold">Final Prize Distribution on Confirmation:</div>
                <div>
                  1st Winner: ₹
                  {Number(arena.firstPrize || 0) > 0 || Number(arena.secondPrize || 0) > 0 || Number(arena.thirdPrize || 0) > 0
                    ? arena.firstPrize || 0
                    : arena.prizePool || 0}
                  {Number(arena.secondPrize || 0) > 0 ? ` • 2nd: ₹${arena.secondPrize}` : ''}
                  {Number(arena.thirdPrize || 0) > 0 ? ` • 3rd: ₹${arena.thirdPrize}` : ''}
                </div>
              </div>
            )}

            <div className="text-xs">
              <label className="text-textSecondary font-bold block mb-1">
                Override Reason (Required only if moving teams between Advancing & Eliminated)
              </label>
              <input
                value={overrideReason}
                onChange={(e) => setOverrideReason(e.target.value)}
                placeholder="Required when manually overriding proposed cutoff"
                className="input-field w-full text-xs"
              />
            </div>

            <div className="flex justify-end gap-2">
              <button onClick={() => setProposal(null)} className="btn-secondary py-2 px-4 text-xs">Close</button>
              <button onClick={handleConfirmAdvancement} disabled={busy} className="btn-primary py-2 px-5 text-xs font-bold">
                Confirm & Lock Round Advancement
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Rollback Confirmation Modal */}
      {rollbackRound && (
        <div className="fixed inset-0 bg-black/85 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <div className="glass-panel max-w-md w-full p-6 space-y-4 border border-secondary/40">
            <h4 className="font-bold text-white flex items-center gap-2">
              <RotateCcw size={17} className="text-secondary" /> Rollback Round {rollbackRound.roundNo}?
            </h4>
            <p className="text-xs text-textSecondary">
              This removes Round {rollbackRound.roundNo} matchups and scores, restores any teams eliminated in this round, reverts unpaired/filler counters, and writes a snapshot to the audit log.
            </p>
            <input
              value={rollbackReason}
              onChange={(e) => setRollbackReason(e.target.value)}
              placeholder="Mandatory audit reason (e.g., Wrong lobby size)"
              className="input-field w-full text-xs"
            />
            <div className="flex justify-end gap-2">
              <button onClick={() => setRollbackRound(null)} className="btn-secondary py-2 px-4 text-xs">Cancel</button>
              <button
                onClick={handleConfirmRollback}
                disabled={busy || !rollbackReason.trim()}
                className="px-4 py-2 rounded-lg bg-secondary text-white text-xs font-bold disabled:opacity-40 cursor-pointer"
              >
                Confirm Rollback
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
