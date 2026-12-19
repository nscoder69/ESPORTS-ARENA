import { Trophy, Award, Swords, AlertTriangle, ShieldCheck } from 'lucide-react';
import type { ArenaMatchDto, ArenaPlayoffBracketDto } from '../../services/arenaService';

interface Props {
  bracket?: ArenaPlayoffBracketDto | null;
}

function PlayoffMatchNode({
  title,
  subtitle,
  match,
  fallbackA,
  fallbackB,
  accentClass = 'border-borderColor',
}: {
  title: string;
  subtitle: string;
  match?: ArenaMatchDto | null;
  fallbackA?: string;
  fallbackB?: string;
  accentClass?: string;
}) {
  const pA = match?.participants?.[0];
  const pB = match?.participants?.[1];
  const rA = pA ? match?.results?.find((r) => r.arenaTeamId === pA.arenaTeamId) : undefined;
  const rB = pB ? match?.results?.find((r) => r.arenaTeamId === pB.arenaTeamId) : undefined;

  const renderSlot = (
    name: string,
    teamId?: string,
    roundsWon?: number
  ) => {
    const isWinner = Boolean(match?.winnerId && teamId && match.winnerId === teamId);
    return (
      <div
        className={`flex items-center justify-between px-2.5 py-1.5 rounded text-xs ${
          isWinner
            ? 'bg-gold/15 border border-gold/40 text-gold font-bold'
            : 'bg-elevated/70 border border-borderColor/50 text-white'
        }`}
      >
        <span className="truncate flex items-center gap-1.5">
          {isWinner && <Trophy size={11} className="text-gold shrink-0" />}
          {name}
        </span>
        {roundsWon !== undefined && (
          <span className="font-mono font-bold text-[11px] shrink-0 ml-2">{roundsWon}R</span>
        )}
      </div>
    );
  };

  return (
    <div className={`glass-panel p-3.5 border ${accentClass} space-y-2`}>
      <div className="flex items-center justify-between gap-2">
        <div>
          <div className="text-[11px] font-extrabold text-primary uppercase tracking-wider">{title}</div>
          <div className="text-[10px] text-textSecondary">{subtitle}</div>
        </div>
        {match && (
          <span
            className={`px-2 py-0.5 rounded text-[9px] font-bold uppercase ${
              match.status === 'VERIFIED'
                ? 'bg-emerald-500/20 text-emerald-400'
                : match.status === 'DISPUTED'
                ? 'bg-secondary/20 text-secondary'
                : 'bg-elevated text-textSecondary'
            }`}
          >
            {match.status}
          </span>
        )}
      </div>
      <div className="space-y-1.5">
        {renderSlot(pA?.teamName || fallbackA || 'TBD', pA?.arenaTeamId, rA?.roundsWon)}
        {renderSlot(pB?.teamName || fallbackB || 'TBD', pB?.arenaTeamId, rB?.roundsWon)}
      </div>
    </div>
  );
}

export default function ArenaPlayoffBracket({ bracket }: Props) {
  if (!bracket || !bracket.enabled) return null;

  const q1Winner = bracket.qualifier1?.winnerName;
  const elimWinner = bracket.eliminator?.winnerName;
  const waitingWinner = bracket.waitingMatch?.winnerName;
  const semiWinner = bracket.semiFinal?.winnerName;
  const grandWinner = bracket.grandFinal?.winnerName;
  const grandLoser =
    bracket.grandFinal?.status === 'VERIFIED' && bracket.grandFinal?.winnerId
      ? bracket.grandFinal.participants.find((p) => p.arenaTeamId !== bracket.grandFinal?.winnerId)?.teamName
      : undefined;

  return (
    <div className="glass-panel p-4 sm:p-5 border border-gold/35 bg-gradient-to-br from-surfaceHighlight/70 to-card space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-borderColor/70 pb-3">
        <div>
          <h4 className="font-display font-bold text-white text-sm sm:text-base flex items-center gap-2">
            <Swords size={16} className="text-gold" /> Top-4 Playoff Bracket (Page System)
          </h4>
          <p className="text-[11px] text-textSecondary mt-0.5">
            Stage: <strong className="text-primary">{bracket.stage.replace(/_/g, ' ')}</strong> • Tie-Breaker:{' '}
            <strong className="text-white">
              {bracket.tieBreakerMode === 'MATCH_ON_POINTS_TIE' ? 'Match on Points+Booyahs Tie' : 'Stats First (RD → H2H)'}
            </strong>
          </p>
        </div>

        {bracket.seeds.length > 0 && (
          <div className="flex flex-wrap gap-1.5">
            {bracket.seeds.map((s) => (
              <span
                key={s.arenaTeamId}
                className="px-2 py-0.5 rounded bg-elevated border border-borderColor text-[10px] font-bold text-white"
              >
                <span className="text-gold">#{s.seed}</span> {s.teamName}
              </span>
            ))}
          </div>
        )}
      </div>

      {bracket.cutoffTieSummary && (
        <div
          className={`px-3 py-2 rounded-xl border text-xs flex items-center gap-2 ${
            bracket.hasUnresolvedCutoffTie
              ? 'bg-amber-500/15 border-amber-500/40 text-amber-300'
              : 'bg-emerald-500/10 border-emerald-500/30 text-emerald-300'
          }`}
        >
          {bracket.hasUnresolvedCutoffTie ? <AlertTriangle size={14} className="shrink-0" /> : <ShieldCheck size={14} className="shrink-0" />}
          <span>{bracket.cutoffTieSummary}</span>
        </div>
      )}

      {/* 5-Match Progression Grid */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
        <div className="space-y-3">
          <PlayoffMatchNode
            title="Match 1 • Qualifier 1"
            subtitle="#1 vs #2 • Winner → Final | Loser → WT1"
            match={bracket.qualifier1}
            fallbackA={bracket.seeds[0] ? `#1 ${bracket.seeds[0].teamName}` : '#1 Seed'}
            fallbackB={bracket.seeds[1] ? `#2 ${bracket.seeds[1].teamName}` : '#2 Seed'}
            accentClass="border-primary/40"
          />
          <PlayoffMatchNode
            title="Match 2 • Eliminator"
            subtitle="#3 vs #4 • Winner → Semi | Loser → WT2"
            match={bracket.eliminator}
            fallbackA={bracket.seeds[2] ? `#3 ${bracket.seeds[2].teamName}` : '#3 Seed'}
            fallbackB={bracket.seeds[3] ? `#4 ${bracket.seeds[3].teamName}` : '#4 Seed'}
            accentClass="border-purple-500/40"
          />
        </div>

        <div className="flex flex-col justify-center">
          <PlayoffMatchNode
            title="Match 3 • Waiting Playoff"
            subtitle="WT1 vs WT2 • Winner → Semi | Loser → 4th"
            match={bracket.waitingMatch}
            fallbackA={bracket.wt1TeamName ? `WT1: ${bracket.wt1TeamName}` : 'WT1 (Loser 1v2)'}
            fallbackB={bracket.wt2TeamName ? `WT2: ${bracket.wt2TeamName}` : 'WT2 (Loser 3v4)'}
            accentClass="border-sky-500/40"
          />
        </div>

        <div className="flex flex-col justify-center">
          <PlayoffMatchNode
            title="Match 4 • Semi-Final"
            subtitle="Win(3v4) vs Win(WT1/WT2) • Loser → 3rd"
            match={bracket.semiFinal}
            fallbackA={elimWinner || 'Winner (3v4)'}
            fallbackB={waitingWinner || 'Winner (WT1 vs WT2)'}
            accentClass="border-amber-500/40"
          />
        </div>

        <div className="flex flex-col justify-center">
          <PlayoffMatchNode
            title="Match 5 • Grand Final"
            subtitle="Win(1v2) vs Win(Semi) • Winner → BOOYAH!"
            match={bracket.grandFinal}
            fallbackA={q1Winner || 'Winner (1v2)'}
            fallbackB={semiWinner || 'Winner (Semi-Final)'}
            accentClass="border-gold/50"
          />
        </div>
      </div>

      {/* Live Podium Placements Strip */}
      {(grandWinner || grandLoser || bracket.thirdPlaceTeamName || bracket.fourthPlaceTeamName) && (
        <div className="grid grid-cols-2 sm:grid-cols-4 gap-2 pt-2 border-t border-borderColor/60 text-xs">
          <div className="p-2.5 rounded-lg bg-gold/15 border border-gold/40">
            <span className="text-[10px] text-gold font-extrabold uppercase flex items-center gap-1">
              <Trophy size={11} /> 1st Place
            </span>
            <strong className="text-white block truncate mt-0.5">{grandWinner || 'TBD'}</strong>
          </div>
          <div className="p-2.5 rounded-lg bg-elevated border border-zinc-400/30">
            <span className="text-[10px] text-zinc-300 font-extrabold uppercase flex items-center gap-1">
              <Award size={11} /> 2nd Place
            </span>
            <strong className="text-white block truncate mt-0.5">{grandLoser || 'TBD'}</strong>
          </div>
          <div className="p-2.5 rounded-lg bg-elevated border border-amber-600/30">
            <span className="text-[10px] text-amber-400 font-extrabold uppercase">3rd Place (Semi Exit)</span>
            <strong className="text-white block truncate mt-0.5">{bracket.thirdPlaceTeamName || 'TBD'}</strong>
          </div>
          <div className="p-2.5 rounded-lg bg-elevated border border-borderColor">
            <span className="text-[10px] text-textSecondary font-extrabold uppercase">4th Place (WT Exit)</span>
            <strong className="text-white block truncate mt-0.5">{bracket.fourthPlaceTeamName || 'TBD'}</strong>
          </div>
        </div>
      )}
    </div>
  );
}
