import { useState, useEffect, useCallback } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import {
  Trophy, Users, Key, ShieldAlert, Copy, CheckCircle,
  Swords, Flame, Flag, AlertTriangle, ArrowLeft, LogOut,
  ChevronDown, ChevronUp, Award, Calendar
} from 'lucide-react';
import {
  type ArenaDto,
  type ArenaTeamDto,
  type ArenaRoundDto,
  type ArenaStandingDto,
  type ArenaPlayerMatchViewDto,
  getPublicArenaById,
  getPublicArenaTeams,
  getPublicArenaRounds,
  getArenaLeaderboard,
  getMyArenaMatch,
  registerSoloArena,
  registerTeamArena,
  joinArenaViaInvite,
  withdrawArena,
  flagMatchDispute,
  isLeagueMatchKind,
  formatArenaMatchKindLabel,
} from '../services/arenaService';
import { getMyTeams } from '../services/teamService';
import { getImageUrl } from '../services/api';
import LoadingSpinner from '../components/LoadingSpinner';
import Pagination from '../components/Pagination';
import { paginateItems } from '../utils/pagination';
import ArenaCountdown from '../components/ArenaCountdown';
import ArenaPlayoffBracket from '../components/arena/ArenaPlayoffBracket';
import { formatArenaDateTime } from '../utils/arenaDate';

export default function ArenaDetail() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const isLoggedIn = Boolean(localStorage.getItem('token'));

  const [arena, setArena] = useState<ArenaDto | null>(null);
  const [teams, setTeams] = useState<ArenaTeamDto[]>([]);
  const [rounds, setRounds] = useState<ArenaRoundDto[]>([]);
  const [standings, setStandings] = useState<ArenaStandingDto[]>([]);
  const [standingsView, setStandingsView] = useState<'OVERALL' | 'REMAINING' | 'ROUND'>('OVERALL');
  const [standingsRoundNo, setStandingsRoundNo] = useState<number>(1);
  const [myMatchView, setMyMatchView] = useState<ArenaPlayerMatchViewDto | null>(null);
  const [myPermanentTeams, setMyPermanentTeams] = useState<any[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);

  const [activeTab, setActiveTab] = useState<'overview' | 'my-match' | 'standings' | 'brackets'>('overview');
  const [showCompletedDetails, setShowCompletedDetails] = useState(false);
  const [expandedMatches, setExpandedMatches] = useState<Record<string, boolean>>({});
  const [rosterPage, setRosterPage] = useState(1);
  const [standingsPage, setStandingsPage] = useState(1);
  const [bracketMatchPages, setBracketMatchPages] = useState<Record<string, number>>({});

  const toggleMatchDetails = (matchId: string) => {
    setExpandedMatches((prev) => ({ ...prev, [matchId]: !prev[matchId] }));
  };

  // Registration form controls
  const [regModeTab, setRegModeTab] = useState<'existing' | 'create' | 'invite'>('existing');
  const [selectedTeamId, setSelectedTeamId] = useState('');
  const [customTeamName, setCustomTeamName] = useState('');
  const [inviteCodeInput, setInviteCodeInput] = useState('');
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const loadData = useCallback(async () => {
    if (!id) return;
    try {
      const [a, t, r, lb] = await Promise.all([
        getPublicArenaById(id),
        getPublicArenaTeams(id),
        getPublicArenaRounds(id),
        getArenaLeaderboard(id, standingsView, standingsView === 'ROUND' ? standingsRoundNo : undefined),
      ]);
      setArena(a);
      setTeams(t);
      setRounds(r);
      setStandings(lb);
      if (r.length > 0 && standingsRoundNo > r.length) {
        setStandingsRoundNo(r[r.length - 1].roundNo);
      }

      if (isLoggedIn) {
        const [mm, pt] = await Promise.all([
          getMyArenaMatch(id).catch(() => null),
          getMyTeams().catch(() => []),
        ]);
        setMyMatchView(mm);
        setMyPermanentTeams(pt);
        if (pt.length > 0 && !selectedTeamId) {
          setSelectedTeamId(pt[0].id);
        }
      }
    } catch (err) {
      console.error('Failed loading Arena details', err);
    } finally {
      setLoading(false);
    }
  }, [id, isLoggedIn, standingsView, standingsRoundNo, selectedTeamId]);

  useEffect(() => {
    loadData();
    const handler = () => loadData();
    window.addEventListener('arenasUpdated', handler);
    window.addEventListener('walletUpdated', handler);
    return () => {
      window.removeEventListener('arenasUpdated', handler);
      window.removeEventListener('walletUpdated', handler);
    };
  }, [loadData]);

  const copyText = (text: string, tag: string) => {
    navigator.clipboard.writeText(text);
    setCopiedId(tag);
    setTimeout(() => setCopiedId(null), 1500);
  };

  const requireAuthOrRedirect = () => {
    if (!isLoggedIn) {
      navigate('/login');
      return false;
    }
    return true;
  };

  const handleSoloRegister = async () => {
    if (!id || !requireAuthOrRedirect()) return;
    setBusy(true);
    try {
      await registerSoloArena(id);
      window.dispatchEvent(new CustomEvent('walletUpdated'));
      await loadData();
      setActiveTab('my-match');
    } catch (err: any) {
      alert(err.response?.data?.message || 'Registration failed');
    } finally {
      setBusy(false);
    }
  };

  const handleTeamRegister = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!id || !requireAuthOrRedirect()) return;
    setBusy(true);
    try {
      if (regModeTab === 'invite') {
        await joinArenaViaInvite(id, inviteCodeInput.trim());
      } else if (regModeTab === 'existing') {
        await registerTeamArena(id, { teamId: selectedTeamId });
      } else {
        await registerTeamArena(id, { teamName: customTeamName.trim() });
      }
      window.dispatchEvent(new CustomEvent('walletUpdated'));
      await loadData();
      setActiveTab('my-match');
    } catch (err: any) {
      alert(err.response?.data?.message || 'Registration failed');
    } finally {
      setBusy(false);
    }
  };

  const handleWithdraw = async () => {
    if (!id || !arena) return;
    if (!confirm(`Withdraw from "${arena.name}"? Your entry fee (if any) will be refunded automatically.`)) return;
    setBusy(true);
    try {
      await withdrawArena(id);
      window.dispatchEvent(new CustomEvent('walletUpdated'));
      await loadData();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Withdraw failed');
    } finally {
      setBusy(false);
    }
  };

  const handleDispute = async (matchId: string) => {
    const reason = prompt('Describe the score dispute or rule violation:');
    if (!reason || !reason.trim()) return;
    setBusy(true);
    try {
      await flagMatchDispute(matchId, reason.trim());
      await loadData();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Dispute request failed');
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingSpinner fullScreen text="Loading Arena..." />;
  if (!arena) {
    return (
      <div className="max-w-3xl mx-auto px-4 py-16 text-center space-y-4">
        <p className="text-white text-xl font-bold">Arena Not Found</p>
        <button onClick={() => navigate('/')} className="btn-primary py-2 px-5 text-xs">
          Back Home
        </button>
      </div>
    );
  }

  const isCompleted = arena.status === 'ARENA_COMPLETED';
  const isRegisteredUser = Boolean(myMatchView?.registered);
  const canViewArenaDetails = !isCompleted || (isRegisteredUser && showCompletedDetails);
  const myActiveScheduledMatch =
    isRegisteredUser && !myMatchView?.eliminated
      ? myMatchView?.myMatches?.find((m) => m.isSchedulePublished && m.scheduledAt) || null
      : null;

  const championStanding = isCompleted
    ? standings.find((s) => (arena.winnerTeamId ? s.arenaTeamId === arena.winnerTeamId : s.teamStatus === 'CHAMPION')) || standings[0]
    : null;
  const winnerName = arena.winnerTeamName || championStanding?.teamName || null;
  const secondStanding = isCompleted
    ? (arena.secondPlaceTeamId ? standings.find((s) => s.arenaTeamId === arena.secondPlaceTeamId) : null) ||
      standings.find((s) => s.teamName !== winnerName)
    : null;
  const secondName = arena.secondPlaceTeamName || secondStanding?.teamName || null;
  const thirdStanding = isCompleted
    ? (arena.thirdPlaceTeamId ? standings.find((s) => s.arenaTeamId === arena.thirdPlaceTeamId) : null) ||
      standings.find((s) => s.teamName !== winnerName && s.teamName !== secondName)
    : null;
  const thirdName = arena.thirdPlaceTeamName || thirdStanding?.teamName || null;

  const hasRankPrizes =
    Number(arena.firstPrize || 0) > 0 || Number(arena.secondPrize || 0) > 0 || Number(arena.thirdPrize || 0) > 0;
  const firstPrizeAmt = hasRankPrizes ? Number(arena.firstPrize || 0) : Number(arena.prizePool || 0);
  const secondPrizeAmt = Number(arena.secondPrize || 0);
  const thirdPrizeAmt = Number(arena.thirdPrize || 0);

  return (
    <div className="max-w-6xl mx-auto px-4 sm:px-6 py-8 space-y-6">
      <button
        onClick={() => navigate(-1)}
        className="text-xs font-bold text-textSecondary hover:text-white flex items-center gap-1 cursor-pointer"
      >
        <ArrowLeft size={14} /> Back
      </button>

      {/* Hero Poster & Header */}
      <div className="glass-panel overflow-hidden border border-primary/30 shadow-card-dark">
        {arena.posterUrl && (
          <div className="relative h-56 sm:h-72 bg-background">
            <img src={getImageUrl(arena.posterUrl)} alt={arena.name} className="w-full h-full object-cover" />
            <div className="absolute inset-0 bg-gradient-to-t from-card via-card/50 to-transparent" />
          </div>
        )}
        <div className="p-5 sm:p-7 space-y-4">
          <div className="flex flex-col md:flex-row md:items-start justify-between gap-4">
            <div className="space-y-2">
              <div className="flex flex-wrap items-center gap-2">
                <span className="px-2.5 py-0.5 rounded bg-primary/20 border border-primary/40 text-xs font-extrabold text-primary">
                  {arena.status.replace(/_/g, ' ')}
                </span>
                <span className="px-2.5 py-0.5 rounded bg-elevated border border-borderColor text-xs font-bold text-white">
                  {arena.teamType} • {arena.advancementType.replace('_', ' ')}
                </span>
                {arena.matchMode && (
                  <span className="px-2.5 py-0.5 rounded bg-secondary/20 text-secondary text-xs font-bold">
                    {arena.matchMode.replace('_', ' ')}
                  </span>
                )}
              </div>
              <h1 className="text-3xl sm:text-4xl font-display font-extrabold text-white">{arena.name}</h1>
              {arena.startAt && (
                <div className="inline-flex items-center gap-1.5 text-xs font-bold text-primary">
                  <Calendar size={14} />
                  <span>Starts: {formatArenaDateTime(arena.startAt)}</span>
                </div>
              )}
              {arena.description && <p className="text-sm text-textSecondary max-w-2xl">{arena.description}</p>}
              {isRegisteredUser && !isCompleted && arena.status !== 'CANCELLED' && (
                <div className="pt-2">
                  {myActiveScheduledMatch?.scheduledAt ? (
                    <ArenaCountdown
                      targetIso={myActiveScheduledMatch.scheduledAt}
                      label={`Round ${myActiveScheduledMatch.roundNo} • Lobby #${myActiveScheduledMatch.lobbyNo} Starts In`}
                      completedLabel="Match Time Reached • Check Room Details"
                    />
                  ) : arena.status === 'REGISTRATION_OPEN' && arena.startAt ? (
                    <ArenaCountdown
                      targetIso={arena.startAt}
                      label="Tournament Starts In"
                      completedLabel="Tournament Starting"
                    />
                  ) : arena.startAt && new Date(arena.startAt).getTime() > Date.now() ? (
                    <ArenaCountdown
                      targetIso={arena.startAt}
                      label="Tournament Starts In"
                      completedLabel="Started • Awaiting Match Schedule"
                    />
                  ) : !myMatchView?.eliminated && arena.status !== 'REGISTRATION_OPEN' ? (
                    <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-xl bg-elevated border border-borderColor text-xs font-semibold text-textSecondary">
                      Awaiting match schedule from Admin — countdown begins once scheduled.
                    </div>
                  ) : null}
                </div>
              )}
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-3 gap-3 shrink-0">
              <div className="bg-elevated/80 border border-borderColor rounded-xl p-3 text-center">
                <span className="text-[10px] text-textSecondary font-bold uppercase block">Prize Pool</span>
                <strong className="text-lg text-gold font-extrabold">₹{arena.prizePool}</strong>
                {hasRankPrizes && (
                  <span className="block text-[10px] text-textSecondary mt-0.5">
                    1st ₹{firstPrizeAmt} • 2nd ₹{secondPrizeAmt} • 3rd ₹{thirdPrizeAmt}
                  </span>
                )}
              </div>
              <div className="bg-elevated/80 border border-borderColor rounded-xl p-3 text-center">
                <span className="text-[10px] text-textSecondary font-bold uppercase block">Entry Fee</span>
                <strong className="text-lg text-white font-extrabold">
                  {arena.entryFee > 0 ? `₹${arena.entryFee}` : 'FREE'}
                </strong>
              </div>
              <div className="bg-elevated/80 border border-borderColor rounded-xl p-3 text-center col-span-2 sm:col-span-1">
                <span className="text-[10px] text-textSecondary font-bold uppercase block">Min Level</span>
                <strong className="text-lg text-primary font-extrabold">Lvl {arena.minLevel}+</strong>
              </div>
            </div>
          </div>

          {/* Completed Arena Podium: Winner (BOOYAH!), 2nd Place & 3rd Place */}
          {isCompleted && (
            <div className="space-y-4 pt-2 border-t border-borderColor/60">
              <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
                {/* 1st Place — BOOYAH Winner */}
                <div className="p-4 rounded-xl bg-gradient-to-br from-gold/25 via-primary/10 to-gold/10 border border-gold/50 space-y-1.5 shadow-gold-sm">
                  <div className="flex items-center justify-between">
                    <span className="inline-flex items-center gap-1.5 text-[10px] uppercase tracking-widest text-gold font-extrabold">
                      <Trophy size={13} className="text-gold" /> 1st Place • BOOYAH!
                    </span>
                    {firstPrizeAmt > 0 && <span className="text-xs font-extrabold text-gold">₹{firstPrizeAmt}</span>}
                  </div>
                  <div className="text-lg font-display font-extrabold text-white truncate">{winnerName || 'Winner TBD'}</div>
                  {championStanding && (
                    <div className="text-[11px] text-textSecondary">
                      <strong className="text-gold">{championStanding.totalPoints}</strong> pts • {championStanding.booyahs} wins
                      {arena.matchMode !== 'CLASH_SQUAD' ? ` • ${championStanding.kills} kills` : ''}
                    </div>
                  )}
                </div>

                {/* 2nd Place */}
                <div className="p-4 rounded-xl bg-elevated/90 border border-zinc-400/40 space-y-1.5">
                  <div className="flex items-center justify-between">
                    <span className="inline-flex items-center gap-1.5 text-[10px] uppercase tracking-widest text-zinc-300 font-extrabold">
                      <Award size={13} className="text-zinc-300" /> 2nd Place
                    </span>
                    {secondPrizeAmt > 0 && <span className="text-xs font-extrabold text-zinc-200">₹{secondPrizeAmt}</span>}
                  </div>
                  <div className="text-lg font-display font-bold text-white truncate">{secondName || '—'}</div>
                  {secondStanding && (
                    <div className="text-[11px] text-textSecondary">
                      <strong className="text-white">{secondStanding.totalPoints}</strong> pts • {secondStanding.booyahs} wins
                      {arena.matchMode !== 'CLASH_SQUAD' ? ` • ${secondStanding.kills} kills` : ''}
                    </div>
                  )}
                </div>

                {/* 3rd Place */}
                <div className="p-4 rounded-xl bg-elevated/90 border border-amber-600/40 space-y-1.5">
                  <div className="flex items-center justify-between">
                    <span className="inline-flex items-center gap-1.5 text-[10px] uppercase tracking-widest text-amber-400 font-extrabold">
                      <Award size={13} className="text-amber-400" /> 3rd Place
                    </span>
                    {thirdPrizeAmt > 0 && <span className="text-xs font-extrabold text-amber-300">₹{thirdPrizeAmt}</span>}
                  </div>
                  <div className="text-lg font-display font-bold text-white truncate">{thirdName || '—'}</div>
                  {thirdStanding && (
                    <div className="text-[11px] text-textSecondary">
                      <strong className="text-white">{thirdStanding.totalPoints}</strong> pts • {thirdStanding.booyahs} wins
                      {arena.matchMode !== 'CLASH_SQUAD' ? ` • ${thirdStanding.kills} kills` : ''}
                    </div>
                  )}
                </div>
              </div>

              {isRegisteredUser ? (
                <div className="flex justify-end">
                  <button
                    type="button"
                    onClick={() => setShowCompletedDetails((prev) => !prev)}
                    className="btn-secondary py-2 px-4 text-xs font-bold flex items-center gap-1.5"
                  >
                    {showCompletedDetails ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
                    {showCompletedDetails ? 'Hide Match Details' : 'Details'}
                  </button>
                </div>
              ) : (
                <p className="text-xs text-textSecondary text-center">
                  Arena concluded — Winners (1st Booyah, 2nd &amp; 3rd Place) shown above.
                </p>
              )}
            </div>
          )}

          {/* Eliminated Banner */}
          {myMatchView?.eliminated && canViewArenaDetails && (
            <div className="p-4 rounded-xl bg-secondary/15 border border-secondary/40 text-secondary flex items-center gap-3 text-xs sm:text-sm font-semibold">
              <AlertTriangle size={20} className="shrink-0" />
              <span>
                Eliminated in Round {myMatchView.eliminatedInRound}. You can still view live brackets and overall standings below.
              </span>
            </div>
          )}
        </div>
      </div>

      {canViewArenaDetails && (
        <>
          {/* Navigation Tabs */}
          <div className="flex gap-2 overflow-x-auto hide-scrollbar border-b border-borderColor pb-1">
        {(['overview', 'my-match', 'standings', 'brackets'] as const).map((tabKey) => {
          if (tabKey === 'my-match' && !myMatchView?.registered) return null;
          return (
            <button
              key={tabKey}
              onClick={() => setActiveTab(tabKey)}
              className={`px-4 py-2 text-xs sm:text-sm font-bold whitespace-nowrap cursor-pointer border-b-2 transition-all ${
                activeTab === tabKey ? 'text-primary border-primary' : 'text-textSecondary border-transparent hover:text-white'
              }`}
            >
              {tabKey === 'overview'
                ? `Overview & Teams (${teams.length})`
                : tabKey === 'my-match'
                ? 'My Match & Room'
                : tabKey === 'standings'
                ? 'Leaderboard'
                : `Brackets (${rounds.length})`}
            </button>
          );
        })}
      </div>

      {/* Tab Content */}
      {activeTab === 'overview' && (
        <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
          {/* Registration Card */}
          <div className="glass-panel p-5 space-y-4 h-fit border border-borderColor">
            <h3 className="font-bold text-white flex items-center gap-2">
              <Flame size={16} className="text-primary" /> Registration
            </h3>

            {myMatchView?.registered && myMatchView.myTeam ? (
              <div className="space-y-3 text-xs">
                <div className="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/30 space-y-1.5">
                  <div className="flex items-center gap-1.5 text-emerald-400 font-bold">
                    <CheckCircle size={14} /> Registered as {myMatchView.myTeam.teamName}
                  </div>
                  <div className="text-textSecondary">Status: <strong className="text-white">{myMatchView.myTeam.status}</strong></div>
                  {myMatchView.myTeam.inviteCode && (
                    <div className="flex items-center justify-between pt-2 border-t border-emerald-500/20">
                      <span>Invite Code: <strong className="font-mono text-primary">{myMatchView.myTeam.inviteCode}</strong></span>
                      <button
                        onClick={() => copyText(myMatchView.myTeam!.inviteCode!, 'invite')}
                        className="text-primary hover:underline cursor-pointer flex items-center gap-1"
                      >
                        <Copy size={12} /> {copiedId === 'invite' ? 'Copied' : 'Copy'}
                      </button>
                    </div>
                  )}
                </div>

                {arena.status === 'REGISTRATION_OPEN' && (
                  <button
                    onClick={handleWithdraw}
                    disabled={busy}
                    className="w-full py-2 rounded-lg bg-secondary/15 border border-secondary/30 text-secondary text-xs font-bold hover:bg-secondary/25 cursor-pointer flex items-center justify-center gap-1.5"
                  >
                    <LogOut size={13} /> Withdraw Registration
                  </button>
                )}
              </div>
            ) : arena.status === 'REGISTRATION_OPEN' ? (
              arena.teamType === 'SOLO' ? (
                <div className="space-y-3 text-xs">
                  <p className="text-textSecondary">
                    1-tap instant Solo registration using your verified Free Fire profile. Entry fee: <strong className="text-gold">₹{arena.entryFee}</strong>.
                  </p>
                  <button onClick={handleSoloRegister} disabled={busy} className="btn-primary w-full py-2.5 text-xs font-bold">
                    {isLoggedIn ? 'Register Solo Now' : 'Login to Register'}
                  </button>
                </div>
              ) : (
                <form onSubmit={handleTeamRegister} className="space-y-3 text-xs">
                  <div className="flex gap-1 bg-elevated p-1 rounded-lg">
                    <button
                      type="button"
                      onClick={() => setRegModeTab('existing')}
                      className={`flex-1 py-1 rounded text-[11px] font-bold cursor-pointer ${regModeTab === 'existing' ? 'bg-primary text-black' : 'text-textSecondary'}`}
                    >
                      My Team
                    </button>
                    <button
                      type="button"
                      onClick={() => setRegModeTab('create')}
                      className={`flex-1 py-1 rounded text-[11px] font-bold cursor-pointer ${regModeTab === 'create' ? 'bg-primary text-black' : 'text-textSecondary'}`}
                    >
                      New Squad
                    </button>
                    <button
                      type="button"
                      onClick={() => setRegModeTab('invite')}
                      className={`flex-1 py-1 rounded text-[11px] font-bold cursor-pointer ${regModeTab === 'invite' ? 'bg-primary text-black' : 'text-textSecondary'}`}
                    >
                      Invite Code
                    </button>
                  </div>

                  {regModeTab === 'existing' && (
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Select Your {arena.teamType} Team</label>
                      {myPermanentTeams.length > 0 ? (
                        <select value={selectedTeamId} onChange={(e) => setSelectedTeamId(e.target.value)} className="input-field w-full text-xs">
                          {myPermanentTeams.map((t) => (
                            <option key={t.id} value={t.id}>{t.name}</option>
                          ))}
                        </select>
                      ) : (
                        <p className="text-amber-400">No existing teams found. Use &quot;New Squad&quot; to register and invite teammates!</p>
                      )}
                    </div>
                  )}

                  {regModeTab === 'create' && (
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Arena Team Name</label>
                      <input
                        required
                        value={customTeamName}
                        onChange={(e) => setCustomTeamName(e.target.value)}
                        placeholder={`e.g. Inferno ${arena.teamType}`}
                        className="input-field w-full text-xs"
                      />
                    </div>
                  )}

                  {regModeTab === 'invite' && (
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Arena Invite Code</label>
                      <input
                        required
                        value={inviteCodeInput}
                        onChange={(e) => setInviteCodeInput(e.target.value.toUpperCase())}
                        placeholder="e.g. AR9X2K..."
                        className="input-field w-full text-xs font-mono uppercase"
                      />
                    </div>
                  )}

                  <button
                    type="submit"
                    disabled={busy || (regModeTab === 'existing' && myPermanentTeams.length === 0)}
                    className="btn-primary w-full py-2.5 text-xs font-bold disabled:opacity-40"
                  >
                    {regModeTab === 'invite' ? 'Join Team' : `Register Team (₹${arena.entryFee})`}
                  </button>
                </form>
              )
            ) : (
              <p className="text-xs text-textSecondary">
                Registration is currently closed ({arena.status.replace(/_/g, ' ')}).
              </p>
            )}
          </div>

          {/* Registered Teams Roster Directory */}
          <div className="lg:col-span-2 glass-panel p-5 space-y-4">
            <h3 className="font-bold text-white flex items-center gap-2">
              <Users size={16} className="text-primary" /> Registered Roster ({teams.length})
            </h3>
            {teams.length === 0 ? (
              <p className="text-xs text-textSecondary">No teams registered yet. Be the first!</p>
            ) : (() => {
              const { slice: pagedTeams, currentPage, startIndex } = paginateItems(teams, rosterPage, 15);
              return (
                <div className="space-y-3">
                  <div className="overflow-x-auto">
                    <table className="w-full text-left text-xs">
                      <thead>
                        <tr className="border-b border-borderColor text-textSecondary uppercase text-[11px]">
                          <th className="py-2.5 px-3 w-14">S.No</th>
                          <th className="py-2.5 px-3">Team Name</th>
                          <th className="py-2.5 px-3">Leader</th>
                          <th className="py-2.5 px-3 text-right">Status</th>
                        </tr>
                      </thead>
                      <tbody>
                        {pagedTeams.map((t, index) => {
                          const leaderName =
                            t.captainName ||
                            t.members.find((m) => m.memberRole?.toLowerCase() === 'captain')?.gameName ||
                            t.members[0]?.gameName ||
                            '-';
                          const otherMembers = t.members.filter(
                            (m) => m.userId !== t.captainId && m.memberRole?.toLowerCase() !== 'captain'
                          );
                          return (
                            <tr key={t.id} className="border-b border-borderColor/40 hover:bg-surfaceHighlight/40 transition-colors">
                              <td className="py-3 px-3 font-mono font-bold text-primary">{startIndex + index + 1}</td>
                              <td className="py-3 px-3">
                                <div className="font-bold text-white">{t.teamName}</div>
                                {otherMembers.length > 0 && (
                                  <div className="text-[11px] text-textSecondary mt-0.5">
                                    {otherMembers.map((m) => m.gameName).join(', ')}
                                  </div>
                                )}
                              </td>
                              <td className="py-3 px-3 font-semibold text-gold">{leaderName}</td>
                              <td className="py-3 px-3 text-right">
                                <span
                                  className={`px-2 py-0.5 rounded text-[10px] font-bold ${
                                    t.status === 'ELIMINATED'
                                      ? 'bg-secondary/20 text-secondary'
                                      : t.status === 'CHAMPION'
                                      ? 'bg-gold/20 text-gold'
                                      : 'bg-emerald-500/20 text-emerald-400'
                                  }`}
                                >
                                  {t.status}
                                </span>
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                  <Pagination currentPage={currentPage} totalItems={teams.length} pageSize={15} onPageChange={setRosterPage} />
                </div>
              );
            })()}
          </div>
        </div>
      )}

      {activeTab === 'my-match' && myMatchView?.registered && (
        <div className="space-y-4">
          {!myMatchView.activeMatch ? (
            <div className="glass-panel p-8 text-center text-sm text-textSecondary">
              Round matchups have not started yet. Check back once Admin generates Round 1.
            </div>
          ) : (
            <div className="space-y-4">
              {myMatchView.myMatches?.map((m) => {
                const isExpanded = Boolean(expandedMatches[`my-${m.id}`]);
                return (
                  <div key={m.id} className="glass-panel p-5 border border-primary/30 space-y-4">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <span className="px-2.5 py-0.5 rounded bg-primary/20 text-primary font-bold text-xs">
                          Round {m.roundNo} • Lobby #{m.lobbyNo}
                        </span>
                        <span className="px-2 py-0.5 rounded bg-elevated border border-borderColor/60 text-[10px] font-semibold text-textSecondary">
                          {m.participants.length} Teams
                        </span>
                        {m.matchKind !== 'REGULAR' && (
                          <span
                            className={`px-2 py-0.5 rounded text-xs font-bold ${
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
                      <span className="text-xs font-bold text-textSecondary">{m.status}</span>
                    </div>

                    {m.isSchedulePublished && m.scheduledAt && (
                      <div className="flex flex-wrap items-center justify-between gap-2 bg-primary/10 border border-primary/30 rounded-xl px-3.5 py-2.5">
                        <span className="inline-flex items-center gap-1.5 text-xs font-bold text-primary">
                          <Calendar size={13} /> Scheduled: {formatArenaDateTime(m.scheduledAt)}
                        </span>
                        {!myMatchView.eliminated && !isCompleted && (
                          <ArenaCountdown
                            targetIso={m.scheduledAt}
                            label="Match In"
                            completedLabel="Match Time Reached"
                            compact
                          />
                        )}
                      </div>
                    )}

                    {!myMatchView.eliminated && (
                      <div className="p-4 rounded-xl bg-elevated border border-primary/30 flex flex-wrap items-center justify-between gap-3 text-xs">
                        <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
                          <Key size={16} className="text-primary shrink-0" />
                          <div className="inline-flex items-center gap-1.5 whitespace-nowrap shrink-0">
                            <span className="text-textSecondary">
                              Room ID:{' '}
                              <strong className="text-white font-mono text-sm inline-block min-w-[56px] border-b border-borderColor/70 pb-0.5">
                                {m.roomId || ''}
                              </strong>
                            </span>
                            {m.roomId && (
                              <button
                                type="button"
                                onClick={() => copyText(m.roomId!, `rid-${m.id}`)}
                                className="p-1 rounded bg-card border border-borderColor hover:border-primary/50 text-primary cursor-pointer inline-flex items-center justify-center"
                                title={copiedId === `rid-${m.id}` ? 'Copied Room ID' : 'Copy Room ID'}
                                aria-label="Copy Room ID"
                              >
                                {copiedId === `rid-${m.id}` ? <CheckCircle size={13} className="text-emerald-400" /> : <Copy size={13} />}
                              </button>
                            )}
                          </div>
                          <div className="inline-flex items-center gap-1.5 whitespace-nowrap shrink-0">
                            <span className="text-textSecondary">
                              Pass:{' '}
                              <strong className="text-white font-mono text-sm inline-block min-w-[40px] border-b border-borderColor/70 pb-0.5">
                                {m.roomPassword || ''}
                              </strong>
                            </span>
                            {m.roomPassword && (
                              <button
                                type="button"
                                onClick={() => copyText(m.roomPassword!, `rpwd-${m.id}`)}
                                className="p-1 rounded bg-card border border-borderColor hover:border-primary/50 text-primary cursor-pointer inline-flex items-center justify-center"
                                title={copiedId === `rpwd-${m.id}` ? 'Copied Password' : 'Copy Password'}
                                aria-label="Copy Password"
                              >
                                {copiedId === `rpwd-${m.id}` ? <CheckCircle size={13} className="text-emerald-400" /> : <Copy size={13} />}
                              </button>
                            )}
                          </div>
                        </div>

                        <div className="flex items-center gap-2">
                          <button
                            type="button"
                            onClick={() => toggleMatchDetails(`my-${m.id}`)}
                            className="px-3 py-1.5 rounded bg-card border border-borderColor hover:border-primary/40 text-xs font-bold text-white flex items-center gap-1 cursor-pointer"
                          >
                            {isExpanded ? <ChevronUp size={13} /> : <ChevronDown size={13} />}
                            {isExpanded ? 'Hide Details' : 'Details'}
                          </button>
                          {m.status !== 'DISPUTED' && m.status !== 'VERIFIED' && (
                            <button
                              onClick={() => handleDispute(m.id)}
                              disabled={busy}
                              className="px-3 py-1.5 rounded bg-secondary/15 border border-secondary/30 text-secondary font-bold flex items-center gap-1 cursor-pointer"
                            >
                              <Flag size={12} /> Flag Dispute
                            </button>
                          )}
                        </div>
                      </div>
                    )}

                    {myMatchView.eliminated && (
                      <div className="flex justify-end">
                        <button
                          type="button"
                          onClick={() => toggleMatchDetails(`my-${m.id}`)}
                          className="px-3 py-1.5 rounded bg-elevated border border-borderColor text-xs font-bold text-white flex items-center gap-1 cursor-pointer"
                        >
                          {isExpanded ? <ChevronUp size={13} /> : <ChevronDown size={13} />}
                          {isExpanded ? 'Hide Details' : 'Details'}
                        </button>
                      </div>
                    )}

                    {m.disputeReason && (
                      <p className="text-xs text-secondary flex items-center gap-1.5">
                        <ShieldAlert size={13} /> Dispute active: {m.disputeReason}
                      </p>
                    )}

                    {isExpanded && (
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-xs pt-2 border-t border-borderColor/50">
                        {m.participants.map((p) => {
                          const res = m.results.find((r) => r.arenaTeamId === p.arenaTeamId);
                          return (
                            <div key={p.arenaTeamId} className="flex items-center justify-between px-3 py-2 rounded bg-surfaceHighlight/60">
                              <span className="font-semibold text-white">#{p.slotNo} {p.teamName}</span>
                              {res ? (
                                <span className="text-primary font-bold">
                                  {arena.matchMode === 'CLASH_SQUAD'
                                    ? `${res.roundsWon}R`
                                    : `P${res.placement ?? '-'} • ${res.kills}K`}{' '}
                                  •{' '}
                                  {isLeagueMatchKind(m.matchKind)
                                    ? `${res.points} pts`
                                    : m.winnerId === p.arenaTeamId
                                    ? 'WIN'
                                    : 'LOSS'}
                                </span>
                              ) : (
                                <span className="text-textSecondary">Scheduled</span>
                              )}
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}

      {activeTab === 'standings' && (
        <div className="glass-panel p-5 space-y-4">
          <div className="flex flex-wrap items-center gap-2">
            {(['OVERALL', 'REMAINING', 'ROUND'] as const).map((v) => (
              <button
                key={v}
                onClick={() => setStandingsView(v)}
                className={`px-3 py-1.5 rounded text-xs font-bold cursor-pointer ${
                  standingsView === v ? 'bg-primary text-black' : 'bg-elevated text-textSecondary hover:text-white'
                }`}
              >
                {v === 'OVERALL' ? 'Overall Leaderboard' : v === 'REMAINING' ? 'Remaining Teams' : 'Per Round'}
              </button>
            ))}
            {standingsView === 'ROUND' && rounds.length > 0 && (
              <select
                value={standingsRoundNo}
                onChange={(e) => setStandingsRoundNo(Number(e.target.value))}
                className="input-field py-1 px-2 text-xs"
              >
                {rounds.map((r) => (
                  <option key={r.id} value={r.roundNo}>Round {r.roundNo}</option>
                ))}
              </select>
            )}
          </div>

          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-borderColor text-textSecondary uppercase">
                  <th className="py-2.5 px-3">Rank</th>
                  <th className="py-2.5 px-3">Team</th>
                  <th className="py-2.5 px-3">Status</th>
                  <th className="py-2.5 px-3">Wins / Booyahs</th>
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
                  <tr key={s.arenaTeamId} className="border-b border-borderColor/40">
                    <td className="py-2.5 px-3 font-extrabold text-gold">#{s.teamRank ?? '-'}</td>
                    <td className="py-2.5 px-3 font-bold text-white">{s.teamName}</td>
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

      {activeTab === 'brackets' && (
        <div className="space-y-5">
          {arena.playoffBracket?.enabled && <ArenaPlayoffBracket bracket={arena.playoffBracket} />}
          {rounds.length === 0 ? (
            <div className="glass-panel p-8 text-center text-xs text-textSecondary">
              Brackets and lobbies will appear once Admin closes registration and generates Round 1.
            </div>
          ) : (
            rounds.map((r) => {
              const mPage = bracketMatchPages[r.id] || 1;
              const { slice: pagedMatches, currentPage: safeMPage } = paginateItems(r.matches, mPage, 10);
              return (
                <div key={r.id} className="glass-panel p-5 space-y-3">
                  <div className="flex items-center justify-between border-b border-borderColor pb-2">
                    <div className="flex items-center gap-2">
                      <Swords size={15} className="text-primary" />
                      <strong className="text-white text-sm">Round {r.roundNo}</strong>
                      {r.finalLobby && <span className="text-[10px] font-extrabold px-2 py-0.5 rounded bg-gold/20 text-gold">GRAND FINAL LOBBY</span>}
                    </div>
                    <span className="text-xs text-textSecondary">{r.status}</span>
                  </div>
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
                    {pagedMatches.map((m) => {
                      const isExpanded = Boolean(expandedMatches[`brk-${m.id}`]);
                      const myLobby = myMatchView?.myMatches?.find((mm) => mm.id === m.id);
                      const shownRoomId = myLobby?.roomId || m.roomId || '';
                      const shownPwd = myLobby?.roomPassword || m.roomPassword || '';
                      return (
                        <div key={m.id} className="bg-surfaceHighlight/60 border border-borderColor/60 rounded-lg p-3 space-y-2.5">
                          <div className="flex flex-wrap items-center justify-between gap-2">
                            <div className="flex items-center gap-2">
                              <span className="font-bold text-white">
                                Lobby #{m.lobbyNo}
                                {m.matchKind !== 'REGULAR'
                                  ? ` (${formatArenaMatchKindLabel(m.matchKind, m.countsForTeamName)})`
                                  : ''}
                              </span>
                              <span className="px-1.5 py-0.5 rounded bg-elevated border border-borderColor/60 text-[10px] text-textSecondary">
                                {m.participants.length} Teams
                              </span>
                            </div>
                            <span className="text-[10px] text-textSecondary">
                              {m.isSchedulePublished && m.scheduledAt ? formatArenaDateTime(m.scheduledAt) : m.status}
                            </span>
                          </div>

                          <div className="flex flex-wrap items-center justify-between gap-2 bg-elevated/60 border border-borderColor/50 rounded px-2.5 py-1.5">
                            <div className="flex flex-wrap items-center gap-3 text-[11px] text-textSecondary">
                              <span>
                                Room ID:{' '}
                                <strong className="font-mono text-white inline-block min-w-[48px] border-b border-borderColor/70 pb-0.5">
                                  {shownRoomId}
                                </strong>
                              </span>
                              <span>
                                Pass:{' '}
                                <strong className="font-mono text-white inline-block min-w-[40px] border-b border-borderColor/70 pb-0.5">
                                  {shownPwd}
                                </strong>
                              </span>
                            </div>
                            <button
                              type="button"
                              onClick={() => toggleMatchDetails(`brk-${m.id}`)}
                              className="px-2.5 py-1 rounded bg-card border border-borderColor hover:border-primary/40 text-[11px] font-bold text-white flex items-center gap-1 cursor-pointer"
                            >
                              {isExpanded ? <ChevronUp size={12} /> : <ChevronDown size={12} />}
                              {isExpanded ? 'Hide Details' : 'Details'}
                            </button>
                          </div>

                          {isExpanded && (
                            <div className="space-y-1 pt-2 border-t border-borderColor/50">
                              {m.participants.map((p) => (
                                <div key={p.arenaTeamId} className="flex items-center justify-between">
                                  <span className={m.winnerId === p.arenaTeamId ? 'text-gold font-bold' : 'text-textSecondary'}>
                                    #{p.slotNo} {p.teamName} {m.winnerId === p.arenaTeamId ? '★' : ''}
                                  </span>
                                  {(() => {
                                    const res = m.results.find((mr) => mr.arenaTeamId === p.arenaTeamId);
                                    return res ? (
                                      <span className="text-primary font-bold">
                                        {isLeagueMatchKind(m.matchKind)
                                          ? `${res.points} pts`
                                          : `${res.roundsWon}R${m.winnerId === p.arenaTeamId ? ' • WIN' : ''}`}
                                      </span>
                                    ) : null;
                                  })()}
                                </div>
                              ))}
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                  <Pagination
                    currentPage={safeMPage}
                    totalItems={r.matches.length}
                    pageSize={10}
                    onPageChange={(next) => setBracketMatchPages((prev) => ({ ...prev, [r.id]: next }))}
                  />
                </div>
              );
            })
          )}
        </div>
      )}
        </>
      )}
    </div>
  );
}
