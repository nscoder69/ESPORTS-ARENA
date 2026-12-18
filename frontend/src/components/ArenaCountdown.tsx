import { useState, useEffect } from 'react';
import { Clock } from 'lucide-react';

interface ArenaCountdownProps {
  targetIso?: string | null;
  label?: string;
  completedLabel?: string;
  compact?: boolean;
}

export default function ArenaCountdown({
  targetIso,
  label = 'Starts In',
  completedLabel = 'Match Started',
  compact = false,
}: ArenaCountdownProps) {
  const [nowMs, setNowMs] = useState(() => Date.now());

  useEffect(() => {
    if (!targetIso) return;
    setNowMs(Date.now());
    const interval = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(interval);
  }, [targetIso]);

  if (!targetIso) return null;
  const targetMs = new Date(targetIso).getTime();
  if (Number.isNaN(targetMs)) return null;

  const diffMs = targetMs - nowMs;
  if (diffMs <= 0) {
    return (
      <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-xl bg-secondary/15 border border-secondary/40 text-xs font-extrabold text-secondary">
        <span className="w-2 h-2 rounded-full bg-secondary animate-pulse" />
        {completedLabel}
      </div>
    );
  }

  const totalSeconds = Math.floor(diffMs / 1000);
  const days = Math.floor(totalSeconds / 86400);
  const hours = Math.floor((totalSeconds % 86400) / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;

  const units = [
    { val: days, unit: 'Days' },
    { val: hours, unit: 'Hrs' },
    { val: minutes, unit: 'Min' },
    { val: seconds, unit: 'Sec' },
  ];

  return (
    <div
      className={`inline-flex flex-wrap items-center gap-2.5 rounded-xl bg-elevated/90 border border-primary/40 ${
        compact ? 'px-3 py-2' : 'px-4 py-2.5'
      }`}
    >
      <div className="flex items-center gap-1.5 text-[11px] font-extrabold text-primary uppercase tracking-wider">
        <Clock size={compact ? 13 : 14} className="shrink-0" />
        <span>{label}</span>
      </div>
      <div className="flex items-center gap-1.5">
        {units.map((u, i) => (
          <div key={u.unit} className="flex items-center gap-1.5">
            <div className="bg-background/90 border border-borderColor rounded-lg px-2 py-1 text-center min-w-[38px]">
              <div className={`font-mono font-extrabold text-white leading-none ${compact ? 'text-xs' : 'text-sm'}`}>
                {String(u.val).padStart(2, '0')}
              </div>
              <div className="text-[9px] uppercase text-textSecondary font-bold mt-0.5 leading-none">{u.unit}</div>
            </div>
            {i < units.length - 1 && <span className="text-primary font-extrabold text-xs">:</span>}
          </div>
        ))}
      </div>
    </div>
  );
}
