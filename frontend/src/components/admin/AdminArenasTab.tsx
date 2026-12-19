import { useState, useEffect, useCallback } from 'react';
import {
  Flame, Plus, RefreshCw, Edit3, Lock, Unlock, XCircle, Trash2,
  Users, Image as ImageIcon, X
} from 'lucide-react';
import {
  type ArenaDto,
  type ArenaTeamDto,
  getAdminArenas,
  openArenaRegistration,
  closeArenaRegistration,
  cancelArena,
  deleteArena,
  getArenaRegistrationsAdmin,
} from '../../services/arenaService';
import { getImageUrl } from '../../services/api';
import AdminArenaRoundManager from './AdminArenaRoundManager';
import AdminArenaCreateModal from './AdminArenaCreateModal';
import Pagination from '../Pagination';
import { paginateItems } from '../../utils/pagination';
import { formatArenaDateTime } from '../../utils/arenaDate';

export default function AdminArenasTab() {
  const [arenas, setArenas] = useState<ArenaDto[]>([]);
  const [selectedArenaId, setSelectedArenaId] = useState<string | null>(null);
  const [registrations, setRegistrations] = useState<ArenaTeamDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [panelTab, setPanelTab] = useState<'manage' | 'teams'>('manage');
  const [arenasPage, setArenasPage] = useState(1);
  const [regsPage, setRegsPage] = useState(1);

  // Create/Edit Modal
  const [modalOpen, setModalOpen] = useState(false);
  const [editingArena, setEditingArena] = useState<ArenaDto | null>(null);

  const fetchArenas = useCallback(async () => {
    setLoading(true);
    try {
      const list = await getAdminArenas();
      setArenas(list);
      setSelectedArenaId((prev) => (prev && list.some((a) => a.id === prev) ? prev : null));
    } catch (err) {
      console.error('Failed loading arenas', err);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    fetchArenas();
    const handler = () => fetchArenas();
    window.addEventListener('adminUpdated', handler);
    window.addEventListener('arenasUpdated', handler);
    return () => {
      window.removeEventListener('adminUpdated', handler);
      window.removeEventListener('arenasUpdated', handler);
    };
  }, [fetchArenas]);

  const selectedArena = arenas.find((a) => a.id === selectedArenaId) || null;

  const fetchRegistrations = useCallback(async (arenaId: string) => {
    try {
      const list = await getArenaRegistrationsAdmin(arenaId);
      setRegistrations(list);
    } catch (err) {
      console.error('Failed loading registrations', err);
    }
  }, []);

  useEffect(() => {
    if (selectedArenaId) {
      fetchRegistrations(selectedArenaId);
    } else {
      setRegistrations([]);
    }
  }, [selectedArenaId, fetchRegistrations]);

  const openCreateModal = () => {
    setEditingArena(null);
    setModalOpen(true);
  };

  const openEditModal = (a: ArenaDto) => {
    setEditingArena(a);
    setModalOpen(true);
  };

  const handleLifecycle = async (action: 'open' | 'close' | 'cancel' | 'delete') => {
    if (!selectedArena) return;
    setBusy(true);
    try {
      if (action === 'open') {
        await openArenaRegistration(selectedArena.id);
      } else if (action === 'close') {
        if (!confirm(`Close registration for "${selectedArena.name}"? If teams < ${selectedArena.minTeams}, fees will auto-refund and cancel.`)) {
          setBusy(false);
          return;
        }
        await closeArenaRegistration(selectedArena.id);
      } else if (action === 'cancel') {
        const reason = prompt('Enter cancellation reason (registered fees will be auto-refunded):', 'Cancelled by Admin');
        if (!reason) {
          setBusy(false);
          return;
        }
        await cancelArena(selectedArena.id, reason);
      } else if (action === 'delete') {
        if (!confirm(`Delete Arena "${selectedArena.name}"? Active registrations will be refunded automatically.`)) {
          setBusy(false);
          return;
        }
        await deleteArena(selectedArena.id);
      }
      await fetchArenas();
      if (action !== 'delete') {
        await fetchRegistrations(selectedArena.id);
      }
    } catch (err: any) {
      alert(err.response?.data?.message || 'Arena lifecycle action failed');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="flex-grow max-w-7xl mx-auto w-full px-6 py-8 flex flex-col lg:flex-row gap-8">
      {/* Left Sidebar: Arena List */}
      <div className="w-full lg:w-1/3 space-y-4">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-white font-display font-bold text-xl flex items-center gap-2">
            <Flame size={20} className="text-primary" /> Arena Championships
          </h3>
          <div className="flex items-center gap-2">
            <button onClick={fetchArenas} className="text-textSecondary hover:text-white cursor-pointer" title="Refresh Arenas">
              <RefreshCw size={16} />
            </button>
            <button onClick={openCreateModal} className="btn-primary py-1.5 px-3 text-xs font-bold flex items-center gap-1">
              <Plus size={14} /> New Arena
            </button>
          </div>
        </div>

        {loading ? (
          <div className="glass-panel p-8 text-center text-textSecondary text-xs">Loading Arenas...</div>
        ) : arenas.length === 0 ? (
          <div className="glass-panel p-8 text-center space-y-3 border border-borderColor">
            <Flame size={28} className="text-primary mx-auto opacity-80" />
            <p className="text-sm font-semibold text-white">No Arenas Created Yet</p>
            <p className="text-xs text-textSecondary">
              Arena showcase remains hidden from players on Home until you create and publish an Arena.
            </p>
            <button onClick={openCreateModal} className="btn-primary py-2 px-4 text-xs font-bold">
              Create First Arena
            </button>
          </div>
        ) : (() => {
          const { slice: pagedArenas, currentPage } = paginateItems(arenas, arenasPage, 6);
          return (
            <div className="space-y-3">
              <div className="space-y-3">
                {pagedArenas.map((a) => {
                  const selected = a.id === selectedArenaId;
                  return (
                    <button
                      key={a.id}
                      onClick={() => setSelectedArenaId((prev) => (prev === a.id ? null : a.id))}
                      className={`w-full text-left glass-panel p-3.5 transition-all cursor-pointer border ${
                        selected ? 'border-primary bg-primary/10 shadow-fire-sm' : 'border-borderColor hover:border-primary/40'
                      }`}
                    >
                      <div className="flex items-start gap-3">
                        {a.posterUrl ? (
                          <img src={getImageUrl(a.posterUrl)} alt={a.name} className="w-16 h-12 rounded-lg object-cover shrink-0 border border-borderColor" />
                        ) : (
                          <div className="w-16 h-12 rounded-lg bg-elevated border border-borderColor flex items-center justify-center shrink-0">
                            <ImageIcon size={16} className="text-textSecondary" />
                          </div>
                        )}
                        <div className="min-w-0 flex-1">
                          <div className="flex items-center justify-between gap-2">
                            <span className="font-bold text-white text-sm truncate">{a.name}</span>
                            <span className="text-[10px] font-extrabold px-1.5 py-0.5 rounded bg-elevated text-primary shrink-0">
                              {a.teamType}
                            </span>
                          </div>
                          <div className="flex flex-wrap items-center gap-2 mt-1.5 text-[11px]">
                            <span
                              className={`px-2 py-0.5 rounded font-bold ${
                                a.status === 'DRAFT'
                                  ? 'bg-zinc-700/60 text-zinc-300'
                                  : a.status === 'REGISTRATION_OPEN'
                                  ? 'bg-emerald-500/20 text-emerald-400'
                                  : a.status === 'CANCELLED'
                                  ? 'bg-secondary/20 text-secondary'
                                  : a.status === 'ARENA_COMPLETED'
                                  ? 'bg-gold/20 text-gold'
                                  : 'bg-primary/20 text-primary'
                              }`}
                            >
                              {a.status.replace(/_/g, ' ')}
                            </span>
                            <span className="text-textSecondary">{a.registeredTeamCount} teams</span>
                            <span className="text-gold font-bold">₹{a.prizePool}</span>
                          </div>
                        </div>
                      </div>
                    </button>
                  );
                })}
              </div>
              <Pagination currentPage={currentPage} totalItems={arenas.length} pageSize={6} onPageChange={setArenasPage} />
            </div>
          );
        })()}
      </div>

      {/* Right Main Panel */}
      <div className="flex-1 min-w-0">
        {!selectedArena ? (
          <div className="glass-panel p-12 text-center space-y-2 border border-borderColor">
            <Flame size={28} className="text-primary mx-auto opacity-80" />
            <p className="text-sm font-semibold text-white">No Arena Selected</p>
            <p className="text-xs text-textSecondary">
              Click any Arena on the left to inspect all details, rules, registrations, and rounds.
            </p>
          </div>
        ) : (
          <div className="space-y-6">
            {/* Arena Summary, Full Config Details & Action Header */}
            <div className="glass-panel p-5 border border-borderColor space-y-4">
              <div className="flex items-start justify-between gap-4">
                <div className="flex items-start gap-4 min-w-0">
                  {selectedArena.posterUrl && (
                    <img
                      src={getImageUrl(selectedArena.posterUrl)}
                      alt={selectedArena.name}
                      className="w-28 h-20 rounded-xl object-cover border border-primary/30 shrink-0 shadow-fire-sm"
                    />
                  )}
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2 mb-1">
                      <h2 className="text-2xl font-display font-bold text-white">{selectedArena.name}</h2>
                      <span className="px-2 py-0.5 rounded bg-elevated border border-borderColor text-[10px] font-bold text-primary">
                        {selectedArena.status.replace(/_/g, ' ')}
                      </span>
                    </div>
                    <p className="text-xs text-textSecondary">{selectedArena.description || 'Multi-round Arena competition.'}</p>
                  </div>
                </div>
                <button
                  onClick={() => setSelectedArenaId(null)}
                  className="text-textSecondary hover:text-white cursor-pointer p-1 rounded hover:bg-elevated shrink-0"
                  title="Close details"
                >
                  <X size={18} />
                </button>
              </div>

              {/* Full Arena Configuration Details Grid */}
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 bg-surfaceHighlight/60 border border-borderColor/60 rounded-xl p-3.5 text-xs">
                <div>
                  <span className="text-[10px] uppercase text-textSecondary block">Mode & Format</span>
                  <strong className="text-white">
                    {selectedArena.matchMode ? selectedArena.matchMode.replace(/_/g, ' ') : 'Post-Close'} • {selectedArena.advancementType.replace(/_/g, ' ')}
                  </strong>
                </div>
                <div>
                  <span className="text-[10px] uppercase text-textSecondary block">Team Type & Level</span>
                  <strong className="text-white">{selectedArena.teamType} • Min Lvl {selectedArena.minLevel}</strong>
                </div>
                <div>
                  <span className="text-[10px] uppercase text-textSecondary block">Entry / Prize Pool</span>
                  <strong className="text-gold">₹{selectedArena.entryFee} / ₹{selectedArena.prizePool}</strong>
                  {(Number(selectedArena.firstPrize || 0) > 0 || Number(selectedArena.secondPrize || 0) > 0 || Number(selectedArena.thirdPrize || 0) > 0) && (
                    <span className="block text-[10px] text-textSecondary mt-0.5">
                      1st: ₹{selectedArena.firstPrize || 0} • 2nd: ₹{selectedArena.secondPrize || 0} • 3rd: ₹{selectedArena.thirdPrize || 0}
                    </span>
                  )}
                </div>
                <div>
                  <span className="text-[10px] uppercase text-textSecondary block">Teams Cap</span>
                  <strong className="text-white">
                    {selectedArena.registeredTeamCount} Reg (Min {selectedArena.minTeams}{selectedArena.maxTeams ? ` / Max ${selectedArena.maxTeams}` : ''})
                  </strong>
                </div>
                <div>
                  <span className="text-[10px] uppercase text-textSecondary block">Shuffle Strategy</span>
                  <strong className="text-primary">{selectedArena.shuffleStrategy.replace(/_/g, ' ')}</strong>
                </div>
                {selectedArena.matchMode === 'CLASH_SQUAD' ? (
                  <>
                    <div>
                      <span className="text-[10px] uppercase text-textSecondary block">CS Target & Scoring</span>
                      <strong className="text-white">
                        {selectedArena.advancementType === 'POINT_BASED'
                          ? `8R (Fixed) • Win: ${selectedArena.scoringConfig?.csWinPoints ?? 2} • Loss: 4R=0.2, 5R=0.3, 6R=0.4, 7R=0.5`
                          : `${selectedArena.scoringConfig?.csTargetRounds ?? 8}R • W:${selectedArena.scoringConfig?.csWinPoints ?? 2} / CL:${selectedArena.scoringConfig?.csCloseLossPoints ?? 0.5}`}
                      </strong>
                    </div>
                    <div>
                      <span className="text-[10px] uppercase text-textSecondary block">Rest Gap</span>
                      <strong className="text-white">{selectedArena.restGapMinutes} mins</strong>
                    </div>
                  </>
                ) : (
                  <>
                    <div>
                      <span className="text-[10px] uppercase text-textSecondary block">Lobby / Final Cap</span>
                      <strong className="text-white">{selectedArena.lobbySize} / {selectedArena.finalistCount}</strong>
                    </div>
                    <div>
                      <span className="text-[10px] uppercase text-textSecondary block">FM Scoring</span>
                      <strong className="text-white">
                        {selectedArena.scoringConfig?.killPoints ?? 1} pt/kill • Booyah +{selectedArena.scoringConfig?.booyahBonus ?? 0}
                      </strong>
                    </div>
                  </>
                )}
                <div>
                  <span className="text-[10px] uppercase text-textSecondary block">Start / Deadline / Progress</span>
                  <strong className="text-white block">
                    {selectedArena.startAt ? `Starts ${formatArenaDateTime(selectedArena.startAt)}` : `Round ${selectedArena.currentRoundNo}`}
                  </strong>
                  {selectedArena.regCloseAt && (
                    <span className="text-[10px] text-textSecondary block mt-0.5">
                      Deadline: {formatArenaDateTime(selectedArena.regCloseAt)}
                    </span>
                  )}
                </div>
              </div>

              {/* Action Controls Row */}
              <div className="flex flex-wrap items-center gap-2">
                {selectedArena.status !== 'ARENA_COMPLETED' && selectedArena.status !== 'CANCELLED' && (
                  <button
                    onClick={() => openEditModal(selectedArena)}
                    disabled={busy}
                    className="px-3 py-1.5 rounded bg-elevated border border-borderColor hover:border-primary/40 text-xs font-bold text-white flex items-center gap-1 cursor-pointer"
                  >
                    <Edit3 size={13} /> Edit / Poster
                  </button>
                )}
                {selectedArena.status === 'DRAFT' && (
                  <button
                    onClick={() => handleLifecycle('open')}
                    disabled={busy}
                    className="btn-primary py-1.5 px-3 text-xs font-bold flex items-center gap-1"
                  >
                    <Unlock size={13} /> Publish & Open Reg
                  </button>
                )}
                {selectedArena.status === 'REGISTRATION_OPEN' && (
                  <button
                    onClick={() => handleLifecycle('close')}
                    disabled={busy}
                    className="btn-primary py-1.5 px-3 text-xs font-bold flex items-center gap-1"
                  >
                    <Lock size={13} /> Close Registration
                  </button>
                )}
                {selectedArena.status !== 'ARENA_COMPLETED' && selectedArena.status !== 'CANCELLED' && (
                  <button
                    onClick={() => handleLifecycle('cancel')}
                    disabled={busy}
                    className="px-3 py-1.5 rounded bg-secondary/15 border border-secondary/30 text-secondary hover:bg-secondary/25 text-xs font-bold flex items-center gap-1 cursor-pointer"
                  >
                    <XCircle size={13} /> Cancel & Refund
                  </button>
                )}
                <button
                  onClick={() => handleLifecycle('delete')}
                  disabled={busy}
                  className="px-2.5 py-1.5 rounded bg-elevated border border-borderColor text-textSecondary hover:text-secondary text-xs font-bold cursor-pointer ml-auto"
                  title="Delete Arena"
                >
                  <Trash2 size={13} />
                </button>
              </div>

              {/* Workspace Switch */}
              <div className="flex gap-2 border-t border-borderColor pt-3">
                <button
                  onClick={() => setPanelTab('manage')}
                  className={`px-3 py-1.5 rounded-lg text-xs font-bold cursor-pointer ${
                    panelTab === 'manage' ? 'bg-primary text-black' : 'bg-elevated text-textSecondary hover:text-white'
                  }`}
                >
                  Rounds, Calculator & Standings
                </button>
                <button
                  onClick={() => setPanelTab('teams')}
                  className={`px-3 py-1.5 rounded-lg text-xs font-bold flex items-center gap-1.5 cursor-pointer ${
                    panelTab === 'teams' ? 'bg-primary text-black' : 'bg-elevated text-textSecondary hover:text-white'
                  }`}
                >
                  <Users size={13} /> Registered Teams ({registrations.length})
                </button>
              </div>
            </div>

            {panelTab === 'manage' ? (
              <AdminArenaRoundManager
                arena={selectedArena}
                onRefreshArena={async () => {
                  await fetchArenas();
                  await fetchRegistrations(selectedArena.id);
                }}
              />
            ) : (() => {
              const { slice: pagedRegs, currentPage, startIndex } = paginateItems(registrations, regsPage, 15);
              return (
                <div className="glass-panel p-5 space-y-3">
                  <div className="overflow-x-auto">
                    <table className="w-full text-left text-xs">
                      <thead>
                        <tr className="border-b border-borderColor text-textSecondary uppercase">
                          <th className="py-2.5 px-3 w-12">S.No</th>
                          <th className="py-2.5 px-3">Team / Player</th>
                          <th className="py-2.5 px-3">Leader</th>
                          <th className="py-2.5 px-3">Invite Code</th>
                          <th className="py-2.5 px-3">Roster Members</th>
                          <th className="py-2.5 px-3">Payment</th>
                          <th className="py-2.5 px-3">Status</th>
                        </tr>
                      </thead>
                      <tbody>
                        {pagedRegs.map((team, index) => (
                          <tr key={team.id} className="border-b border-borderColor/40 hover:bg-surfaceHighlight/40">
                            <td className="py-3 px-3 font-mono font-bold text-primary">{startIndex + index + 1}</td>
                            <td className="py-3 px-3 font-bold text-white">{team.teamName}</td>
                            <td className="py-3 px-3 font-semibold text-gold">{team.captainName || team.members[0]?.gameName || '-'}</td>
                            <td className="py-3 px-3 font-mono text-primary">{team.inviteCode || '-'}</td>
                            <td className="py-3 px-3">
                              <div className="flex flex-wrap gap-1.5">
                                {team.members.map((m) => (
                                  <span key={m.userId} className="px-2 py-0.5 rounded bg-elevated border border-borderColor text-[11px] text-textSecondary">
                                    <strong className="text-white">{m.gameName}</strong> ({m.freeFireUid} • L{m.gameLevel})
                                  </span>
                                ))}
                              </div>
                            </td>
                            <td className="py-3 px-3">
                              <span className="text-gold font-semibold">
                                {team.paymentStatus} {team.entryFeePaid > 0 ? `(₹${team.entryFeePaid})` : ''}
                              </span>
                            </td>
                            <td className="py-3 px-3 font-bold text-emerald-400">
                              {team.status} {team.eliminatedInRound ? `(R${team.eliminatedInRound})` : ''}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                  <Pagination currentPage={currentPage} totalItems={registrations.length} pageSize={15} onPageChange={setRegsPage} />
                </div>
              );
            })()}
          </div>
        )}
      </div>

      {/* Guided Step-by-Step Create / Edit Arena Modal */}
      <AdminArenaCreateModal
        isOpen={modalOpen}
        editingArena={editingArena}
        onClose={() => setModalOpen(false)}
        onSaved={async (saved) => {
          await fetchArenas();
          setSelectedArenaId(saved.id);
        }}
      />
    </div>
  );
}
