import { useState, useEffect } from 'react';
import { Link } from 'react-router-dom';
import { motion } from 'framer-motion';
import { Trophy, Users, ChevronRight, Flame, Calendar } from 'lucide-react';
import { getPublicArenas, type ArenaDto } from '../services/arenaService';
import { getImageUrl } from '../services/api';
import ArenaCountdown from '../components/ArenaCountdown';
import { formatArenaDateTime } from '../utils/arenaDate';
import LoadingSpinner from '../components/LoadingSpinner';
import Pagination from '../components/Pagination';
import { paginateItems } from '../utils/pagination';

export default function ArenasList() {
  const [arenas, setArenas] = useState<ArenaDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [page, setPage] = useState(1);

  const load = async () => {
    try {
      setArenas(await getPublicArenas());
    } catch (err) {
      console.error('Failed loading arenas', err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
    window.addEventListener('arenasUpdated', load);
    return () => window.removeEventListener('arenasUpdated', load);
  }, []);

  if (loading) return <LoadingSpinner fullScreen text="Loading Arenas..." />;

  return (
    <div className="max-w-6xl mx-auto px-4 sm:px-6 py-10 space-y-8">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <span className="inline-flex items-center gap-1.5 text-xs font-bold text-primary uppercase tracking-widest mb-1">
            <Flame size={14} /> Arena Championships
          </span>
          <h1 className="text-3xl font-display font-bold text-white">Active Arenas</h1>
        </div>
      </div>

      {arenas.length === 0 ? (
        <div className="glass-panel p-12 text-center text-textSecondary">
          No active Arenas have been published right now. Check back soon!
        </div>
      ) : (() => {
        const { slice, currentPage } = paginateItems(arenas, page, 6);
        return (
          <>
            <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
              {slice.map((arena) => (
                <motion.div key={arena.id} initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }}>
                  <Link
                    to={`/arenas/${arena.id}`}
                    className="block glass-panel overflow-hidden border border-borderColor hover:border-primary/50 transition-all group"
                  >
                    {arena.posterUrl && (
                      <div className="h-44 overflow-hidden bg-background">
                        <img
                          src={getImageUrl(arena.posterUrl)}
                          alt={arena.name}
                          className="w-full h-full object-cover group-hover:scale-105 transition-transform duration-500"
                        />
                      </div>
                    )}
                    <div className="p-5 space-y-3">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="px-2 py-0.5 rounded bg-primary/20 text-primary text-[10px] font-bold uppercase">
                          {arena.status.replace(/_/g, ' ')}
                        </span>
                        <span className="text-xs font-bold text-textSecondary">
                          {arena.teamType} • {arena.advancementType.replace('_', ' ')}
                        </span>
                      </div>
                      <h2 className="text-xl font-display font-bold text-white group-hover:text-primary transition-colors">
                        {arena.name}
                      </h2>
                      {arena.startAt && (
                        <div className="inline-flex items-center gap-1.5 text-xs font-semibold text-primary">
                          <Calendar size={13} />
                          <span>Starts: {formatArenaDateTime(arena.startAt)}</span>
                        </div>
                      )}
                      {arena.isUserRegistered &&
                        arena.status !== 'ARENA_COMPLETED' &&
                        arena.status !== 'CANCELLED' &&
                        (arena.myMatchScheduledAt || arena.startAt) && (
                          <div className="pt-1">
                            <ArenaCountdown
                              targetIso={arena.myMatchScheduledAt || arena.startAt}
                              label={
                                arena.myMatchScheduledAt
                                  ? `R${arena.myMatchRoundNo} Lobby #${arena.myMatchLobbyNo} In`
                                  : 'Starts In'
                              }
                              completedLabel={arena.myMatchScheduledAt ? 'Match Started' : 'Tournament Started'}
                              compact
                            />
                          </div>
                        )}
                      <div className="flex items-center justify-between pt-2 border-t border-borderColor/60 text-xs">
                        <span className="text-gold font-extrabold flex items-center gap-1">
                          <Trophy size={13} /> ₹{arena.prizePool}
                        </span>
                        <span className="text-textSecondary flex items-center gap-1">
                          <Users size={13} /> {arena.registeredTeamCount} Teams
                        </span>
                        <span className="text-primary font-bold flex items-center gap-0.5">
                          Open <ChevronRight size={14} />
                        </span>
                      </div>
                    </div>
                  </Link>
                </motion.div>
              ))}
            </div>
            <Pagination currentPage={currentPage} totalItems={arenas.length} pageSize={6} onPageChange={setPage} />
          </>
        );
      })()}
    </div>
  );
}
