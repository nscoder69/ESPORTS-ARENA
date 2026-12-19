import { useState, useEffect } from 'react';
import {
  X, Trophy, Upload, Map, Swords, Clock, ChevronLeft, ChevronRight,
  CheckCircle, Sliders, Award, Flame
} from 'lucide-react';
import {
  type ArenaDto,
  type ArenaTeamType,
  type ArenaMatchMode,
  type ArenaAdvancementType,
  type ArenaShuffleStrategy,
  type ArenaScoringConfig,
  type ArenaEliminationRules,
  type ArenaCreateRequest,
  defaultArenaScoringConfig,
  createArena,
  updateArena,
} from '../../services/arenaService';
import { getImageUrl } from '../../services/api';
import { formatArenaDateTime } from '../../utils/arenaDate';

interface Props {
  isOpen: boolean;
  editingArena: ArenaDto | null;
  onClose: () => void;
  onSaved: (arena: ArenaDto) => Promise<void>;
}

type WizardStep = 1 | 2 | 3 | 4;

const compressPosterToDataUrl = (file: File): Promise<string> => {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = (ev) => {
      const rawDataUrl = ev.target?.result;
      if (typeof rawDataUrl !== 'string' || !rawDataUrl.startsWith('data:')) {
        reject(new Error('Could not read the selected image file.'));
        return;
      }
      const img = new Image();
      img.onload = () => {
        const tryEncode = (maxWidth: number, quality: number): string => {
          let { width, height } = img;
          if (width > maxWidth) {
            height = Math.max(1, Math.round((height * maxWidth) / width));
            width = maxWidth;
          }
          const canvas = document.createElement('canvas');
          canvas.width = width;
          canvas.height = height;
          const ctx = canvas.getContext('2d');
          if (!ctx) return rawDataUrl;
          ctx.fillStyle = '#111116';
          ctx.fillRect(0, 0, width, height);
          ctx.drawImage(img, 0, 0, width, height);
          return canvas.toDataURL('image/jpeg', quality);
        };

        let encoded = tryEncode(1280, 0.84);
        if (encoded.length > 750_000) {
          encoded = tryEncode(960, 0.72);
        }
        resolve(encoded.length < rawDataUrl.length || rawDataUrl.length > 750_000 ? encoded : rawDataUrl);
      };
      img.onerror = () => {
        if (file.size <= 1_500_000) {
          resolve(rawDataUrl);
        } else {
          reject(new Error('Unsupported or oversized poster image. Please pick a JPG, PNG, or WebP under 1.5 MB.'));
        }
      };
      img.src = rawDataUrl;
    };
    reader.onerror = () => reject(new Error('Failed to read selected poster file.'));
    reader.readAsDataURL(file);
  });
};

export default function AdminArenaCreateModal({ isOpen, editingArena, onClose, onSaved }: Props) {
  const [step, setStep] = useState<WizardStep>(1);
  const [ruleSubStep, setRuleSubStep] = useState<number>(1);
  const [busy, setBusy] = useState(false);

  // Step 1: Basics & Registration Limits
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [posterDataUrl, setPosterDataUrl] = useState<string | null>(null);
  const [posterRemoved, setPosterRemoved] = useState(false);
  const [posterPreview, setPosterPreview] = useState<string | null>(null);
  const [posterError, setPosterError] = useState<string | null>(null);
  const [entryFee, setEntryFee] = useState('50');
  const [prizePool, setPrizePool] = useState('1000');
  const [firstPrize, setFirstPrize] = useState('600');
  const [secondPrize, setSecondPrize] = useState('250');
  const [thirdPrize, setThirdPrize] = useState('150');
  const [minLevel, setMinLevel] = useState('1');
  const [minTeams, setMinTeams] = useState('4');
  const [maxTeams, setMaxTeams] = useState('');
  const [regCloseAt, setRegCloseAt] = useState('');
  const [startAt, setStartAt] = useState('');

  // Step 2: Mode, Team Size & Format
  const [matchMode, setMatchMode] = useState<ArenaMatchMode | ''>('FULL_MAP');
  const [teamType, setTeamType] = useState<ArenaTeamType>('SQUAD');
  const [advancementType, setAdvancementType] = useState<ArenaAdvancementType>('ELIMINATION');

  // Step 3: Mode-Dependent Rules
  const [shuffleStrategy, setShuffleStrategy] = useState<ArenaShuffleStrategy>('RANDOM');
  const [lobbySize, setLobbySize] = useState('13');
  const [finalistCount, setFinalistCount] = useState('13');
  const [matchesPerTeam, setMatchesPerTeam] = useState('3');
  const [totalRounds, setTotalRounds] = useState('');
  const [restGapMinutes, setRestGapMinutes] = useState('10');
  const [scoringConfig, setScoringConfig] = useState<ArenaScoringConfig>(defaultArenaScoringConfig());
  const [eliminationRules, setEliminationRules] = useState<ArenaEliminationRules>({});

  // Step 4: Publish toggle
  const [publishNow, setPublishNow] = useState(true);

  useEffect(() => {
    if (!isOpen) return;
    setStep(1);
    setRuleSubStep(1);
    setPosterError(null);
    if (editingArena) {
      setName(editingArena.name);
      setDescription(editingArena.description || '');
      setPosterDataUrl(null);
      setPosterRemoved(false);
      setPosterPreview(editingArena.posterUrl ? getImageUrl(editingArena.posterUrl) : null);
      setEntryFee(String(editingArena.entryFee));
      setPrizePool(String(editingArena.prizePool));
      setFirstPrize(String(editingArena.firstPrize ?? editingArena.prizePool ?? 0));
      setSecondPrize(String(editingArena.secondPrize ?? 0));
      setThirdPrize(String(editingArena.thirdPrize ?? 0));
      setMinLevel(String(editingArena.minLevel));
      setMinTeams(String(editingArena.minTeams));
      setMaxTeams(editingArena.maxTeams ? String(editingArena.maxTeams) : '');
      setRegCloseAt(editingArena.regCloseAt ? editingArena.regCloseAt.slice(0, 16) : '');
      setStartAt(editingArena.startAt ? editingArena.startAt.slice(0, 16) : '');
      setMatchMode(editingArena.matchMode || '');
      setTeamType(editingArena.teamType);
      setAdvancementType(editingArena.advancementType);
      setShuffleStrategy(editingArena.shuffleStrategy || 'RANDOM');
      setLobbySize(String(editingArena.lobbySize));
      setFinalistCount(String(editingArena.finalistCount));
      setMatchesPerTeam(String(editingArena.matchesPerTeam || 3));
      setTotalRounds(editingArena.totalRounds ? String(editingArena.totalRounds) : '');
      setRestGapMinutes(String(editingArena.restGapMinutes ?? 10));
      setScoringConfig(editingArena.scoringConfig || defaultArenaScoringConfig());
      setEliminationRules(editingArena.eliminationRules || {});
      setPublishNow(editingArena.status !== 'DRAFT');
    } else {
      setName('');
      setDescription('');
      setPosterDataUrl(null);
      setPosterRemoved(false);
      setPosterPreview(null);
      setEntryFee('50');
      setPrizePool('1000');
      setFirstPrize('600');
      setSecondPrize('250');
      setThirdPrize('150');
      setMinLevel('1');
      setMinTeams('4');
      setMaxTeams('');
      setRegCloseAt('');
      setStartAt('');
      setMatchMode('FULL_MAP');
      setTeamType('SQUAD');
      setAdvancementType('ELIMINATION');
      setShuffleStrategy('RANDOM');
      setLobbySize('13');
      setFinalistCount('13');
      setMatchesPerTeam('3');
      setTotalRounds('');
      setRestGapMinutes('10');
      setScoringConfig(defaultArenaScoringConfig());
      setEliminationRules({});
      setPublishNow(true);
    }
  }, [isOpen, editingArena]);

  if (!isOpen) return null;

  const isLockedRegs = Boolean(editingArena && editingArena.registeredTeamCount > 0);
  const isLockedRounds = Boolean(editingArena && editingArena.currentRoundNo > 0);

  const handleModePick = (nextMode: ArenaMatchMode | '') => {
    setMatchMode(nextMode);
    setRuleSubStep(1);
    if (!editingArena) {
      if (nextMode === 'CLASH_SQUAD') {
        setLobbySize('2');
        setFinalistCount('2');
      } else {
        const def = teamType === 'SOLO' ? '50' : teamType === 'DUO' ? '26' : '13';
        setLobbySize(def);
        setFinalistCount(def);
      }
    }
  };

  const handleTeamTypePick = (nextType: ArenaTeamType) => {
    if (isLockedRegs) return;
    setTeamType(nextType);
    if (!editingArena && matchMode !== 'CLASH_SQUAD') {
      const def = nextType === 'SOLO' ? '50' : nextType === 'DUO' ? '26' : '13';
      setLobbySize(def);
      setFinalistCount(def);
    }
  };

  const handlePosterPick = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const raw = e.target.files?.[0];
    e.target.value = '';
    if (!raw) return;
    setPosterError(null);
    try {
      const dataUrl = await compressPosterToDataUrl(raw);
      setPosterDataUrl(dataUrl);
      setPosterRemoved(false);
      setPosterPreview(dataUrl);
    } catch (err: any) {
      setPosterError(err?.message || 'Could not process the selected poster image.');
    }
  };

  // Number of sequential rule sub-steps depends dynamically on Full Map vs Clash Squad vs Deferred
  const getTotalRuleSubSteps = (): number => {
    if (matchMode === 'FULL_MAP') {
      return advancementType === 'ELIMINATION' ? 3 : 2;
    }
    if (matchMode === 'CLASH_SQUAD') {
      return 2;
    }
    return 1;
  };

  const totalRuleSubSteps = getTotalRuleSubSteps();

  const validatePrizes = (): string | null => {
    const p1 = Number(firstPrize || 0);
    const p2 = Number(secondPrize || 0);
    const p3 = Number(thirdPrize || 0);
    const pool = Number(prizePool || 0);
    if (p1 < 0 || p2 < 0 || p3 < 0 || pool < 0) return 'Prize amounts cannot be negative.';
    const sum = p1 + p2 + p3;
    if (sum <= 0 && pool <= 0) return 'Please mention Arena prize amounts (1st Prize / Prize Pool must be > ₹0).';
    if (pool > 0 && sum > pool) return 'Sum of 1st + 2nd + 3rd prizes cannot exceed Total Prize Pool.';
    return null;
  };

  const handleNext = () => {
    if (step === 1) {
      if (!name.trim()) {
        alert('Please enter an Arena Title first.');
        return;
      }
      if (!editingArena && !startAt) {
        alert('Please select Arena Starting Date & Time.');
        return;
      }
      const prizeErr = validatePrizes();
      if (prizeErr) {
        alert(prizeErr);
        return;
      }
    }
    if (step === 2) {
      setRuleSubStep(1);
      setStep(3);
      return;
    }
    if (step === 3) {
      if (ruleSubStep < totalRuleSubSteps) {
        setRuleSubStep((prev) => prev + 1);
      } else {
        setStep(4);
      }
      return;
    }
    if (step < 4) {
      setStep((prev) => (prev + 1) as WizardStep);
    }
  };

  const handleBack = () => {
    if (step === 3 && ruleSubStep > 1) {
      setRuleSubStep((prev) => prev - 1);
      return;
    }
    if (step === 4) {
      setRuleSubStep(totalRuleSubSteps);
      setStep(3);
      return;
    }
    if (step > 1) {
      setStep((prev) => (prev - 1) as WizardStep);
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim()) {
      alert('Arena Title is required.');
      setStep(1);
      return;
    }
    if (!editingArena && !startAt) {
      alert('Please select Arena Starting Date & Time.');
      setStep(1);
      return;
    }
    const prizeErr = validatePrizes();
    if (prizeErr) {
      alert(prizeErr);
      setStep(1);
      return;
    }
    setBusy(true);
    try {
      const p1 = Number(firstPrize || 0);
      const p2 = Number(secondPrize || 0);
      const p3 = Number(thirdPrize || 0);
      const computedPool = Math.max(Number(prizePool || 0), p1 + p2 + p3);
      const payload: ArenaCreateRequest = {
        name: name.trim(),
        description: description.trim(),
        posterUrl: posterDataUrl || (posterRemoved ? '' : undefined),
        teamType,
        matchMode: matchMode || undefined,
        advancementType,
        entryFee: Number(entryFee || 0),
        prizePool: computedPool,
        firstPrize: p1,
        secondPrize: p2,
        thirdPrize: p3,
        minLevel: Number(minLevel || 1),
        minTeams: Number(minTeams || 2),
        maxTeams: maxTeams ? Number(maxTeams) : null,
        lobbySize: matchMode === 'CLASH_SQUAD' ? 2 : Number(lobbySize || 13),
        finalistCount: matchMode === 'CLASH_SQUAD' ? 2 : Number(finalistCount || 13),
        matchesPerTeam: advancementType === 'POINT_BASED' ? Number(matchesPerTeam || 3) : undefined,
        totalRounds: advancementType === 'POINT_BASED' && totalRounds ? Number(totalRounds) : null,
        restGapMinutes: Number(restGapMinutes || 10),
        shuffleStrategy,
        scoringConfig:
          matchMode === 'CLASH_SQUAD' && advancementType === 'POINT_BASED'
            ? { ...scoringConfig, csTargetRounds: 8 }
            : scoringConfig,
        eliminationRules,
        regCloseAt: regCloseAt ? (regCloseAt.length === 16 ? `${regCloseAt}:00` : regCloseAt) : null,
        startAt: startAt ? (startAt.length === 16 ? `${startAt}:00` : startAt) : null,
        publishNow,
      };

      const saved = editingArena
        ? await updateArena(editingArena.id, payload)
        : await createArena(payload);

      onClose();
      await onSaved(saved);
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed saving Arena');
    } finally {
      setBusy(false);
    }
  };

  const updatePlacementPt = (rankKey: string, val: string) => {
    setScoringConfig({
      ...scoringConfig,
      placementPoints: {
        ...scoringConfig.placementPoints,
        [rankKey]: Number(val || 0),
      },
    });
  };

  return (
    <div className="fixed inset-0 bg-black/85 backdrop-blur-sm z-50 flex items-center justify-center p-4">
      <form
        onSubmit={handleSubmit}
        className="glass-panel max-w-2xl w-full p-6 space-y-5 border border-primary/40 max-h-[92vh] overflow-y-auto"
      >
        {/* Modal Header */}
        <div className="flex items-center justify-between border-b border-borderColor pb-3">
          <div>
            <h4 className="font-display font-bold text-white text-lg flex items-center gap-2">
              <Trophy size={18} className="text-primary" />
              {editingArena ? 'Edit Arena & Rules' : 'Create Arena — Guided Setup'}
            </h4>
            <p className="text-[11px] text-textSecondary">
              Configure step by step based on Full Map or Clash Squad mode
            </p>
          </div>
          <button type="button" onClick={onClose} className="text-textSecondary hover:text-white cursor-pointer">
            <X size={18} />
          </button>
        </div>

        {/* Visual 4-Step Bar */}
        <div className="grid grid-cols-4 gap-2 text-[11px] font-bold">
          {[
            { num: 1, label: '1. Poster & Fees' },
            { num: 2, label: '2. Mode & Format' },
            { num: 3, label: `3. ${matchMode === 'CLASH_SQUAD' ? 'CS Rules' : matchMode === 'FULL_MAP' ? 'FM Rules' : 'Rules'}` },
            { num: 4, label: '4. Publish' },
          ].map((item) => {
            const active = step === item.num;
            const passed = step > item.num;
            return (
              <button
                key={item.num}
                type="button"
                onClick={() => {
                  if (item.num === 1 || name.trim()) {
                    setStep(item.num as WizardStep);
                    if (item.num === 3) setRuleSubStep(1);
                  }
                }}
                className={`py-2 px-2 rounded-lg border text-center transition-all cursor-pointer truncate ${
                  active
                    ? 'bg-primary text-black border-primary shadow-fire-sm'
                    : passed
                    ? 'bg-emerald-500/15 text-emerald-400 border-emerald-500/30'
                    : 'bg-elevated text-textSecondary border-borderColor'
                }`}
              >
                {item.label}
              </button>
            );
          })}
        </div>

        {/* STEP 1: Identity, Poster & Fees */}
        {step === 1 && (
          <div className="space-y-4 text-xs">
            <div>
              <label className="text-textSecondary font-bold block mb-1.5">Arena Poster (Shown on Top of Home)</label>
              <div className="flex flex-wrap items-center gap-4">
                {posterPreview ? (
                  <img src={posterPreview} alt="Poster preview" className="w-40 h-24 object-cover rounded-lg border border-primary/40" />
                ) : (
                  <div className="w-40 h-24 rounded-lg bg-elevated border border-dashed border-borderColor flex items-center justify-center text-textSecondary">
                    No Poster Selected
                  </div>
                )}
                <div className="flex flex-wrap items-center gap-2">
                  <label className="btn-secondary py-2 px-4 text-xs font-bold cursor-pointer flex items-center gap-1.5">
                    <Upload size={14} /> {posterPreview ? 'Change Poster' : 'Upload Poster Image'}
                    <input type="file" accept="image/*" onChange={handlePosterPick} className="hidden" />
                  </label>
                  {posterPreview && (
                    <button
                      type="button"
                      onClick={() => {
                        setPosterDataUrl(null);
                        setPosterPreview(null);
                        setPosterRemoved(Boolean(editingArena?.posterUrl));
                        setPosterError(null);
                      }}
                      className="px-3 py-2 rounded-lg bg-elevated border border-borderColor hover:border-secondary/50 text-xs font-bold text-textSecondary hover:text-secondary flex items-center gap-1 cursor-pointer"
                    >
                      <X size={13} /> Remove
                    </button>
                  )}
                </div>
              </div>
              {posterError && <p className="text-secondary text-[11px] font-semibold mt-1.5">{posterError}</p>}
            </div>

            <div>
              <label className="text-textSecondary font-bold block mb-1">Arena Title *</label>
              <input
                required
                value={name}
                onChange={(e) => setName(e.target.value)}
                className="input-field w-full"
                placeholder="e.g., Inferno Championship Season 1"
              />
            </div>

            <div>
              <label className="text-textSecondary font-bold block mb-1">Description</label>
              <textarea
                rows={2}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                className="input-field w-full"
                placeholder="Championship overview, schedule notes & prizes..."
              />
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
              <div>
                <label className="text-textSecondary font-bold block mb-1">Entry Fee (₹)</label>
                <input
                  type="number"
                  min={0}
                  disabled={isLockedRegs}
                  value={entryFee}
                  onChange={(e) => setEntryFee(e.target.value)}
                  className="input-field w-full disabled:opacity-50"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">1st Prize (Winner / Booyah) (₹) *</label>
                <input
                  type="number"
                  min={0}
                  value={firstPrize}
                  onChange={(e) => {
                    const val = e.target.value;
                    setFirstPrize(val);
                    setPrizePool(String(Number(val || 0) + Number(secondPrize || 0) + Number(thirdPrize || 0)));
                  }}
                  className="input-field w-full"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">2nd Place Prize (₹)</label>
                <input
                  type="number"
                  min={0}
                  value={secondPrize}
                  onChange={(e) => {
                    const val = e.target.value;
                    setSecondPrize(val);
                    setPrizePool(String(Number(firstPrize || 0) + Number(val || 0) + Number(thirdPrize || 0)));
                  }}
                  className="input-field w-full"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">3rd Place Prize (₹)</label>
                <input
                  type="number"
                  min={0}
                  value={thirdPrize}
                  onChange={(e) => {
                    const val = e.target.value;
                    setThirdPrize(val);
                    setPrizePool(String(Number(firstPrize || 0) + Number(secondPrize || 0) + Number(val || 0)));
                  }}
                  className="input-field w-full"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">Total Prize Pool (₹) *</label>
                <input
                  type="number"
                  min={1}
                  value={prizePool}
                  onChange={(e) => setPrizePool(e.target.value)}
                  className="input-field w-full"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">Min In-Game Level</label>
                <input
                  type="number"
                  min={1}
                  value={minLevel}
                  onChange={(e) => setMinLevel(e.target.value)}
                  className="input-field w-full"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">Min Teams</label>
                <input
                  type="number"
                  min={2}
                  value={minTeams}
                  onChange={(e) => setMinTeams(e.target.value)}
                  className="input-field w-full"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">Max Teams (Optional)</label>
                <input
                  type="number"
                  min={2}
                  value={maxTeams}
                  onChange={(e) => setMaxTeams(e.target.value)}
                  placeholder="Unlimited"
                  className="input-field w-full"
                />
              </div>
              <div>
                <label className="text-textSecondary font-bold block mb-1">Deadline (Optional)</label>
                <input
                  type="datetime-local"
                  value={regCloseAt}
                  onChange={(e) => setRegCloseAt(e.target.value)}
                  className="input-field w-full"
                />
              </div>
              <div className="col-span-2 sm:col-span-3">
                <label className="text-textSecondary font-bold block mb-1">
                  Arena Starting Date &amp; Time {!editingArena ? '*' : '(Optional)'}
                </label>
                <input
                  type="datetime-local"
                  value={startAt}
                  onChange={(e) => setStartAt(e.target.value)}
                  className="input-field w-full"
                />
              </div>
            </div>
          </div>
        )}

        {/* STEP 2: Mode, Team Size & Format */}
        {step === 2 && (
          <div className="space-y-5 text-xs">
            <div>
              <label className="text-white font-bold text-sm block mb-2">Step 2A — Select Game Mode</label>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                <button
                  type="button"
                  onClick={() => handleModePick('FULL_MAP')}
                  className={`p-3.5 rounded-xl border text-left transition-all cursor-pointer space-y-1.5 ${
                    matchMode === 'FULL_MAP'
                      ? 'border-primary bg-primary/15 shadow-fire-sm'
                      : 'border-borderColor bg-surfaceHighlight/50 hover:border-primary/40'
                  }`}
                >
                  <Map size={18} className="text-primary" />
                  <div className="font-bold text-white">Full Map (BR)</div>
                  <p className="text-[11px] text-textSecondary">Multi-lobby placement & kill points, Grand Final lobby.</p>
                </button>

                <button
                  type="button"
                  onClick={() => handleModePick('CLASH_SQUAD')}
                  className={`p-3.5 rounded-xl border text-left transition-all cursor-pointer space-y-1.5 ${
                    matchMode === 'CLASH_SQUAD'
                      ? 'border-secondary bg-secondary/15 shadow-red-sm'
                      : 'border-borderColor bg-surfaceHighlight/50 hover:border-secondary/40'
                  }`}
                >
                  <Swords size={18} className="text-secondary" />
                  <div className="font-bold text-white">Clash Squad (1v1)</div>
                  <p className="text-[11px] text-textSecondary">Head-to-head brackets, tie decider, close loss pts.</p>
                </button>

                <button
                  type="button"
                  onClick={() => handleModePick('')}
                  className={`p-3.5 rounded-xl border text-left transition-all cursor-pointer space-y-1.5 ${
                    matchMode === ''
                      ? 'border-gold bg-gold/10'
                      : 'border-borderColor bg-surfaceHighlight/50 hover:border-gold/40'
                  }`}
                >
                  <Clock size={18} className="text-gold" />
                  <div className="font-bold text-white">Choose Later</div>
                  <p className="text-[11px] text-textSecondary">Pick mode after registrations close based on turnout.</p>
                </button>
              </div>
            </div>

            <div>
              <label className="text-white font-bold text-sm block mb-2">Step 2B — Select Team Type</label>
              <div className="grid grid-cols-3 gap-3">
                {(['SOLO', 'DUO', 'SQUAD'] as const).map((tt) => (
                  <button
                    key={tt}
                    type="button"
                    disabled={isLockedRegs}
                    onClick={() => handleTeamTypePick(tt)}
                    className={`p-3 rounded-xl border font-bold text-center transition-all cursor-pointer disabled:opacity-50 ${
                      teamType === tt
                        ? 'border-primary bg-primary/15 text-primary'
                        : 'border-borderColor bg-elevated text-textSecondary hover:text-white'
                    }`}
                  >
                    {tt}
                    <span className="block text-[10px] font-normal text-textSecondary mt-0.5">
                      {tt === 'SOLO' ? '1 Player' : tt === 'DUO' ? '2 Players' : '4 Players'}
                    </span>
                  </button>
                ))}
              </div>
            </div>

            <div>
              <label className="text-white font-bold text-sm block mb-2">Step 2C — Advancement Format</label>
              <div className="grid grid-cols-2 gap-3">
                <button
                  type="button"
                  disabled={isLockedRounds}
                  onClick={() => setAdvancementType('ELIMINATION')}
                  className={`p-3.5 rounded-xl border text-left transition-all cursor-pointer disabled:opacity-50 ${
                    advancementType === 'ELIMINATION'
                      ? 'border-primary bg-primary/15'
                      : 'border-borderColor bg-elevated hover:border-primary/40'
                  }`}
                >
                  <div className="font-bold text-white">Elimination Knockout</div>
                  <p className="text-[11px] text-textSecondary mt-0.5">Teams get knocked out each round until Champion is crowned.</p>
                </button>
                <button
                  type="button"
                  disabled={isLockedRounds}
                  onClick={() => setAdvancementType('POINT_BASED')}
                  className={`p-3.5 rounded-xl border text-left transition-all cursor-pointer disabled:opacity-50 ${
                    advancementType === 'POINT_BASED'
                      ? 'border-primary bg-primary/15'
                      : 'border-borderColor bg-elevated hover:border-primary/40'
                  }`}
                >
                  <div className="font-bold text-white">Point-Based League</div>
                  <p className="text-[11px] text-textSecondary mt-0.5">All teams play fixed rounds; highest points win overall.</p>
                </button>
              </div>
            </div>
          </div>
        )}

        {/* STEP 3: Mode-Specific Rules Coming ONE BY ONE */}
        {step === 3 && (
          <div className="space-y-4 text-xs">
            {/* Sequential Sub-step Header */}
            <div className="flex items-center justify-between bg-surfaceHighlight/80 border border-primary/30 rounded-xl px-4 py-2.5">
              <span className="font-bold text-primary flex items-center gap-1.5">
                <Sliders size={14} />
                {matchMode === 'FULL_MAP'
                  ? `Full Map Rule ${ruleSubStep} of ${totalRuleSubSteps}`
                  : matchMode === 'CLASH_SQUAD'
                  ? `Clash Squad Rule ${ruleSubStep} of ${totalRuleSubSteps}`
                  : 'General Pre-Mode Rule 1 of 1'}
              </span>
              <span className="text-[11px] text-textSecondary">
                {matchMode === 'FULL_MAP' ? 'Full Map Battle Royale' : matchMode === 'CLASH_SQUAD' ? 'Clash Squad 1v1' : 'Post-Close Mode'} • {advancementType.replace('_', ' ')}
              </span>
            </div>

            {/* FULL MAP RULE 1: Lobbies & Seeding */}
            {matchMode === 'FULL_MAP' && ruleSubStep === 1 && (
              <div className="glass-panel p-4 border border-borderColor space-y-3">
                <h5 className="font-bold text-white text-sm">Rule 1 — Full Map Lobby & Shuffle Settings</h5>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Max Teams Per Lobby</label>
                    <input
                      type="number"
                      min={2}
                      value={lobbySize}
                      onChange={(e) => setLobbySize(e.target.value)}
                      className="input-field w-full"
                    />
                    <span className="text-[10px] text-textSecondary">Defaults: 50 Solo / 26 Duo / 13 Squad</span>
                  </div>
                  {advancementType === 'ELIMINATION' ? (
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Grand Final Lobby Cap</label>
                      <input
                        type="number"
                        min={2}
                        value={finalistCount}
                        onChange={(e) => setFinalistCount(e.target.value)}
                        className="input-field w-full"
                      />
                      <span className="text-[10px] text-textSecondary">Final Lobby match runs when survivors ≤ cap</span>
                    </div>
                  ) : (
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Matches Per Team (Rounds)</label>
                      <input
                        type="number"
                        min={1}
                        value={matchesPerTeam}
                        onChange={(e) => setMatchesPerTeam(e.target.value)}
                        className="input-field w-full"
                      />
                    </div>
                  )}
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Shuffle Strategy</label>
                    <select
                      value={shuffleStrategy}
                      onChange={(e) => setShuffleStrategy(e.target.value as ArenaShuffleStrategy)}
                      className="input-field w-full"
                    >
                      <option value="RANDOM">Seeded Random (Repeat Minimizer)</option>
                      <option value="STRENGTH_BALANCED">Strength Balanced (Snake Draft)</option>
                    </select>
                  </div>
                  {advancementType === 'POINT_BASED' && (
                    <div>
                      <label className="text-textSecondary font-bold block mb-1">Total League Rounds (Optional)</label>
                      <input
                        type="number"
                        min={1}
                        placeholder="Same as Matches / Team"
                        value={totalRounds}
                        onChange={(e) => setTotalRounds(e.target.value)}
                        className="input-field w-full"
                      />
                    </div>
                  )}
                </div>
              </div>
            )}

            {/* FULL MAP RULE 2: Placement + Kill Points */}
            {matchMode === 'FULL_MAP' && ruleSubStep === 2 && (
              <div className="glass-panel p-4 border border-borderColor space-y-3">
                <h5 className="font-bold text-white text-sm">Rule 2 — Full Map Scoring Table</h5>
                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Points Per Kill</label>
                    <input
                      type="number"
                      step="0.5"
                      min={0}
                      value={scoringConfig.killPoints}
                      onChange={(e) => setScoringConfig({ ...scoringConfig, killPoints: Number(e.target.value || 0) })}
                      className="input-field w-full"
                    />
                  </div>
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Booyah (#1) Extra Bonus</label>
                    <input
                      type="number"
                      step="0.5"
                      min={0}
                      value={scoringConfig.booyahBonus}
                      onChange={(e) => setScoringConfig({ ...scoringConfig, booyahBonus: Number(e.target.value || 0) })}
                      className="input-field w-full"
                    />
                  </div>
                </div>
                <div>
                  <label className="text-textSecondary font-bold block mb-1.5">Placement Points (1st – 10th)</label>
                  <div className="grid grid-cols-5 gap-2">
                    {['1', '2', '3', '4', '5', '6', '7', '8', '9', '10'].map((rankKey) => (
                      <div key={rankKey}>
                        <span className="text-[10px] text-textSecondary block">#{rankKey}</span>
                        <input
                          type="number"
                          step="0.5"
                          value={scoringConfig.placementPoints[rankKey] ?? 0}
                          onChange={(e) => updatePlacementPt(rankKey, e.target.value)}
                          className="input-field py-1 px-2 w-full text-xs"
                        />
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            )}

            {/* FULL MAP RULE 3: Elimination Criteria (Only when ELIMINATION) */}
            {matchMode === 'FULL_MAP' && ruleSubStep === 3 && advancementType === 'ELIMINATION' && (
              <div className="glass-panel p-4 border border-borderColor space-y-3">
                <h5 className="font-bold text-white text-sm">Rule 3 — Full Map Elimination Cutoffs</h5>
                <p className="text-[11px] text-textSecondary">
                  Choose any automatic cutoff below (leave blank to review/confirm survivors manually each round).
                </p>
                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Advance Top K / Lobby</label>
                    <input
                      type="number"
                      min={1}
                      placeholder="e.g. 6"
                      value={eliminationRules.topKPerLobby ?? ''}
                      onChange={(e) =>
                        setEliminationRules({ ...eliminationRules, topKPerLobby: e.target.value ? Number(e.target.value) : null })
                      }
                      className="input-field w-full"
                    />
                  </div>
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Or Global Top N Teams</label>
                    <input
                      type="number"
                      min={1}
                      placeholder="e.g. 13"
                      value={eliminationRules.advanceTopN ?? ''}
                      onChange={(e) =>
                        setEliminationRules({ ...eliminationRules, advanceTopN: e.target.value ? Number(e.target.value) : null })
                      }
                      className="input-field w-full"
                    />
                  </div>
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Or Advance Top %</label>
                    <input
                      type="number"
                      min={1}
                      max={100}
                      placeholder="e.g. 50"
                      value={eliminationRules.advancePercentage ?? ''}
                      onChange={(e) =>
                        setEliminationRules({
                          ...eliminationRules,
                          advancePercentage: e.target.value ? Number(e.target.value) : null,
                        })
                      }
                      className="input-field w-full"
                    />
                  </div>
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Or Min Round Points</label>
                    <input
                      type="number"
                      step="0.5"
                      min={0}
                      placeholder="e.g. 5"
                      value={eliminationRules.minPointsThreshold ?? ''}
                      onChange={(e) =>
                        setEliminationRules({
                          ...eliminationRules,
                          minPointsThreshold: e.target.value ? Number(e.target.value) : null,
                        })
                      }
                      className="input-field w-full"
                    />
                  </div>
                </div>
                <label className="flex items-center gap-2 text-amber-300 font-semibold cursor-pointer pt-1">
                  <input
                    type="checkbox"
                    checked={Boolean(eliminationRules.autoEliminateZeroPoints)}
                    onChange={(e) => setEliminationRules({ ...eliminationRules, autoEliminateZeroPoints: e.target.checked })}
                  />
                  Automatically eliminate teams scoring 0 points in a round
                </label>
              </div>
            )}

            {/* CLASH SQUAD RULE 1: Bracket & Rest Gap */}
            {matchMode === 'CLASH_SQUAD' && ruleSubStep === 1 && (
              <div className="glass-panel p-4 border border-borderColor space-y-3">
                <h5 className="font-bold text-white text-sm">Rule 1 — Clash Squad Pairing & Rest Gap</h5>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Shuffle Strategy</label>
                    <select
                      value={shuffleStrategy}
                      onChange={(e) => setShuffleStrategy(e.target.value as ArenaShuffleStrategy)}
                      className="input-field w-full"
                    >
                      <option value="RANDOM">Seeded Random (Repeat Minimizer)</option>
                      <option value="STRENGTH_BALANCED">Strength Balanced (Swiss Fold)</option>
                    </select>
                  </div>
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Rest Gap Before Filler/Challenge (mins)</label>
                    <input
                      type="number"
                      min={0}
                      value={restGapMinutes}
                      onChange={(e) => setRestGapMinutes(e.target.value)}
                      className="input-field w-full"
                    />
                  </div>
                  {advancementType === 'POINT_BASED' && (
                    <>
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Matches Per Team (Rounds)</label>
                        <input
                          type="number"
                          min={1}
                          value={matchesPerTeam}
                          onChange={(e) => setMatchesPerTeam(e.target.value)}
                          className="input-field w-full"
                        />
                      </div>
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Total League Rounds (Optional)</label>
                        <input
                          type="number"
                          min={1}
                          placeholder="Same as Matches / Team"
                          value={totalRounds}
                          onChange={(e) => setTotalRounds(e.target.value)}
                          className="input-field w-full"
                        />
                      </div>
                    </>
                  )}
                </div>
                <p className="text-[11px] text-amber-300 bg-amber-500/10 border border-amber-500/20 rounded-lg px-3 py-2">
                  {advancementType === 'POINT_BASED'
                    ? 'Odd Team Rule: extra FILLER matches count for BOTH teams while both have quota remaining; finished teams sit out later rounds.'
                    : 'Odd Team Rule: 1 rotating CHALLENGE match will be scheduled after the Rest Gap against an unchallenged team.'}
                </p>
                {advancementType === 'POINT_BASED' && (
                  <div className="p-3 rounded-xl bg-elevated/70 border border-gold/30 space-y-2.5 text-xs">
                    <label className="flex items-center gap-2 font-bold text-white cursor-pointer">
                      <input
                        type="checkbox"
                        checked={Boolean(eliminationRules.playoffsEnabled)}
                        onChange={(e) =>
                          setEliminationRules({
                            ...eliminationRules,
                            playoffsEnabled: e.target.checked,
                            tieBreakerMode: eliminationRules.tieBreakerMode || 'STATS_FIRST',
                          })
                        }
                      />
                      <span className="text-gold">Enable Top-4 Playoff Bracket after League Rounds</span>
                    </label>
                    <p className="text-[11px] text-textSecondary">
                      Runs #1 vs #2 (Qualifier 1), #3 vs #4 (Eliminator), WT1 vs WT2 (loser = 4th), Semi-Final (loser = 3rd), and Grand Final.
                    </p>
                    {Boolean(eliminationRules.playoffsEnabled) && (
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Cutoff Tie-Breaker Policy</label>
                        <select
                          value={eliminationRules.tieBreakerMode || 'STATS_FIRST'}
                          onChange={(e) =>
                            setEliminationRules({ ...eliminationRules, tieBreakerMode: e.target.value })
                          }
                          className="input-field w-full text-xs"
                        >
                          <option value="STATS_FIRST">Stats First (Round Diff → Head-to-Head; match only if still deadlocked)</option>
                          <option value="MATCH_ON_POINTS_TIE">Always Play Sudden-Death Match when #2/#3 or #4/#5 tie on Points + Booyahs</option>
                        </select>
                      </div>
                    )}
                  </div>
                )}
              </div>
            )}

            {/* CLASH SQUAD RULE 2: CS Scoring */}
            {matchMode === 'CLASH_SQUAD' && ruleSubStep === 2 && (
              <div className="glass-panel p-4 border border-borderColor space-y-3">
                <h5 className="font-bold text-white text-sm">Rule 2 — Clash Squad Scoring Rules</h5>
                {advancementType === 'POINT_BASED' ? (
                  <>
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Match Rounds Target</label>
                        <div className="input-field w-full bg-elevated/70 text-white font-bold flex items-center justify-between cursor-default">
                          <span>8 Rounds</span>
                          <span className="text-[10px] px-2 py-0.5 rounded bg-primary/20 text-primary uppercase">Fixed</span>
                        </div>
                      </div>
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Match Win Points (Admin Choice)</label>
                        <input
                          type="number"
                          step="0.5"
                          min={0}
                          value={scoringConfig.csWinPoints}
                          onChange={(e) => setScoringConfig({ ...scoringConfig, csWinPoints: Number(e.target.value || 0) })}
                          className="input-field w-full"
                        />
                      </div>
                    </div>
                    <div className="bg-surfaceHighlight/70 border border-borderColor/70 rounded-xl p-3 space-y-2">
                      <div className="text-[11px] font-bold text-white">
                        Fixed Loss Points Scale (Point Based)
                      </div>
                      <div className="grid grid-cols-2 sm:grid-cols-4 gap-2 text-[11px]">
                        <div className="bg-elevated/80 border border-borderColor/60 rounded-lg px-2.5 py-1.5 flex items-center justify-between">
                          <span className="text-textSecondary">0–3 Wins</span>
                          <strong className="text-white">0 pts</strong>
                        </div>
                        <div className="bg-elevated/80 border border-borderColor/60 rounded-lg px-2.5 py-1.5 flex items-center justify-between">
                          <span className="text-textSecondary">4 Wins</span>
                          <strong className="text-primary">0.2 pts</strong>
                        </div>
                        <div className="bg-elevated/80 border border-borderColor/60 rounded-lg px-2.5 py-1.5 flex items-center justify-between">
                          <span className="text-textSecondary">5 Wins</span>
                          <strong className="text-primary">0.3 pts</strong>
                        </div>
                        <div className="bg-elevated/80 border border-borderColor/60 rounded-lg px-2.5 py-1.5 flex items-center justify-between">
                          <span className="text-textSecondary">6 Wins</span>
                          <strong className="text-primary">0.4 pts</strong>
                        </div>
                        <div className="bg-elevated/80 border border-borderColor/60 rounded-lg px-2.5 py-1.5 flex items-center justify-between sm:col-span-2">
                          <span className="text-textSecondary">7 Wins</span>
                          <strong className="text-gold">0.5 pts</strong>
                        </div>
                        <div className="bg-elevated/80 border border-borderColor/60 rounded-lg px-2.5 py-1.5 flex items-center justify-between sm:col-span-2">
                          <span className="text-textSecondary">Win (8 Rounds)</span>
                          <strong className="text-emerald-400">{scoringConfig.csWinPoints} pts</strong>
                        </div>
                      </div>
                    </div>
                  </>
                ) : (
                  <>
                    <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Match Rounds Target</label>
                        <input
                          type="number"
                          min={1}
                          max={15}
                          value={scoringConfig.csTargetRounds ?? 8}
                          onChange={(e) =>
                            setScoringConfig({ ...scoringConfig, csTargetRounds: Number(e.target.value || 8) })
                          }
                          className="input-field w-full"
                        />
                      </div>
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Match Win Points</label>
                        <input
                          type="number"
                          step="0.5"
                          value={scoringConfig.csWinPoints}
                          onChange={(e) => setScoringConfig({ ...scoringConfig, csWinPoints: Number(e.target.value || 0) })}
                          className="input-field w-full"
                        />
                      </div>
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Close Loss Points</label>
                        <input
                          type="number"
                          step="0.5"
                          value={scoringConfig.csCloseLossPoints}
                          onChange={(e) => setScoringConfig({ ...scoringConfig, csCloseLossPoints: Number(e.target.value || 0) })}
                          className="input-field w-full"
                        />
                      </div>
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Close Loss Min Rounds Won</label>
                        <input
                          type="number"
                          min={1}
                          max={14}
                          value={scoringConfig.csCloseLossMinRounds}
                          onChange={(e) =>
                            setScoringConfig({ ...scoringConfig, csCloseLossMinRounds: Number(e.target.value || 3) })
                          }
                          className="input-field w-full"
                        />
                      </div>
                      <div>
                        <label className="text-textSecondary font-bold block mb-1">Standard Loss Points</label>
                        <input
                          type="number"
                          step="0.5"
                          value={scoringConfig.csLossPoints}
                          onChange={(e) => setScoringConfig({ ...scoringConfig, csLossPoints: Number(e.target.value || 0) })}
                          className="input-field w-full"
                        />
                      </div>
                    </div>
                    <p className="text-[11px] text-textSecondary">
                      Works cleanly for 8-round or custom CS matches. Match winner is determined directly by higher Rounds Won.
                    </p>
                  </>
                )}
              </div>
            )}

            {/* DEFERRED MODE RULE 1 */}
            {matchMode === '' && (
              <div className="glass-panel p-4 border border-borderColor space-y-3">
                <h5 className="font-bold text-white text-sm">Deferred Mode — Pre-Close Settings</h5>
                <p className="text-textSecondary">
                  Since Match Mode will be selected after registration closes, you will configure exact Full Map or Clash Squad lobby sizes and elimination rules in the live Mode Calculator Wizard right before Round 1.
                </p>
                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Default Shuffle Strategy</label>
                    <select
                      value={shuffleStrategy}
                      onChange={(e) => setShuffleStrategy(e.target.value as ArenaShuffleStrategy)}
                      className="input-field w-full"
                    >
                      <option value="RANDOM">Seeded Random</option>
                      <option value="STRENGTH_BALANCED">Strength Balanced</option>
                    </select>
                  </div>
                  <div>
                    <label className="text-textSecondary font-bold block mb-1">Default Rest Gap (mins)</label>
                    <input
                      type="number"
                      min={0}
                      value={restGapMinutes}
                      onChange={(e) => setRestGapMinutes(e.target.value)}
                      className="input-field w-full"
                    />
                  </div>
                </div>
              </div>
            )}
          </div>
        )}

        {/* STEP 4: Final Review & Publish */}
        {step === 4 && (
          <div className="space-y-4 text-xs">
            <div className="glass-panel p-4 border border-primary/30 space-y-3">
              <div className="flex items-start gap-3">
                {posterPreview && (
                  <img src={posterPreview} alt="Arena Poster" className="w-24 h-16 rounded-lg object-cover border border-borderColor shrink-0" />
                )}
                <div>
                  <h5 className="text-base font-bold text-white flex items-center gap-2">
                    <Award size={16} className="text-gold" /> {name}
                  </h5>
                  <p className="text-textSecondary mt-0.5">
                    {matchMode ? matchMode.replace('_', ' ') : 'Mode chosen post-close'} • {teamType} • {advancementType.replace('_', ' ')}
                  </p>
                  <div className="flex flex-wrap gap-3 mt-2 text-textSecondary">
                    <span>Fee: <strong className="text-white">₹{entryFee || 0}</strong></span>
                    <span>Total Prize: <strong className="text-gold">₹{prizePool || 0}</strong></span>
                    <span>
                      Breakdown: <strong className="text-gold">1st ₹{firstPrize || 0}</strong> • 2nd ₹{secondPrize || 0} • 3rd ₹{thirdPrize || 0}
                    </span>
                    <span>Min Lvl: <strong className="text-white">{minLevel}</strong></span>
                    {startAt && (
                      <span>Starts: <strong className="text-primary">{formatArenaDateTime(`${startAt}:00`)}</strong></span>
                    )}
                    {matchMode === 'FULL_MAP' && <span>Lobby: <strong className="text-white">{lobbySize} teams</strong></span>}
                    {matchMode === 'CLASH_SQUAD' && (
                      <span>
                        {advancementType === 'POINT_BASED' ? (
                          <>
                            CS 8R (Fixed) • Win: <strong className="text-primary">{scoringConfig.csWinPoints} pts</strong> • Loss: 4–7R (0.2–0.5)
                          </>
                        ) : (
                          <>
                            CS Win: <strong className="text-primary">{scoringConfig.csWinPoints} pts</strong>
                          </>
                        )}
                      </span>
                    )}
                  </div>
                </div>
              </div>
            </div>

            {!editingArena && (
              <label className="flex items-center gap-2.5 p-3.5 rounded-xl bg-emerald-500/10 border border-emerald-500/30 text-emerald-400 font-bold cursor-pointer">
                <input type="checkbox" checked={publishNow} onChange={(e) => setPublishNow(e.target.checked)} />
                <Flame size={15} />
                Publish immediately to Top of Home showcase & Open Registration
              </label>
            )}
          </div>
        )}

        {/* Footer Navigation Buttons */}
        <div className="flex items-center justify-between pt-3 border-t border-borderColor">
          <div>
            {(step > 1 || (step === 3 && ruleSubStep > 1)) ? (
              <button
                type="button"
                onClick={handleBack}
                className="btn-secondary py-2 px-4 text-xs font-bold flex items-center gap-1"
              >
                <ChevronLeft size={14} /> Previous
              </button>
            ) : (
              <button type="button" onClick={onClose} className="btn-secondary py-2 px-4 text-xs">
                Cancel
              </button>
            )}
          </div>

          <div className="flex items-center gap-2">
            {step < 4 ? (
              <button
                type="button"
                onClick={handleNext}
                className="btn-primary py-2 px-5 text-xs font-bold flex items-center gap-1"
              >
                {step === 3 && ruleSubStep < totalRuleSubSteps ? 'Next Rule' : 'Next Step'} <ChevronRight size={14} />
              </button>
            ) : (
              <button
                type="submit"
                disabled={busy}
                className="btn-primary py-2 px-5 text-xs font-bold flex items-center gap-1.5"
              >
                <CheckCircle size={14} />
                {editingArena ? 'Save Changes' : publishNow ? 'Create & Publish Arena' : 'Save as Draft'}
              </button>
            )}
          </div>
        </div>
      </form>
    </div>
  );
}
