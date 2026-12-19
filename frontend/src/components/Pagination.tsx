import { ChevronLeft, ChevronRight } from 'lucide-react';

interface PaginationProps {
  currentPage: number;
  totalItems: number;
  pageSize: number;
  onPageChange: (page: number) => void;
  className?: string;
}

export default function Pagination({
  currentPage,
  totalItems,
  pageSize,
  onPageChange,
  className = '',
}: PaginationProps) {
  if (totalItems <= pageSize) {
    return null;
  }

  const totalPages = Math.max(1, Math.ceil(totalItems / pageSize));
  const safePage = Math.max(1, Math.min(currentPage, totalPages));
  const startItem = (safePage - 1) * pageSize + 1;
  const endItem = Math.min(safePage * pageSize, totalItems);

  const pageNumbers: Array<number | 'ellipsis'> = [];
  for (let p = 1; p <= totalPages; p++) {
    const isEdge = p === 1 || p === totalPages;
    const isNear = Math.abs(p - safePage) <= 1;
    if (isEdge || isNear) {
      pageNumbers.push(p);
    } else if (pageNumbers[pageNumbers.length - 1] !== 'ellipsis') {
      pageNumbers.push('ellipsis');
    }
  }

  return (
    <div
      className={`flex flex-wrap items-center justify-between gap-3 pt-3 border-t border-borderColor/60 text-xs ${className}`}
    >
      <span className="text-textSecondary">
        Showing <strong className="text-white">{startItem}–{endItem}</strong> of{' '}
        <strong className="text-white">{totalItems}</strong>
      </span>

      <div className="flex items-center gap-1.5">
        <button
          type="button"
          onClick={() => onPageChange(safePage - 1)}
          disabled={safePage <= 1}
          className="px-2.5 py-1 rounded-lg bg-elevated border border-borderColor text-textSecondary hover:text-white disabled:opacity-40 cursor-pointer flex items-center gap-1 transition-colors"
          aria-label="Previous page"
        >
          <ChevronLeft size={14} /> Prev
        </button>

        {pageNumbers.map((item, idx) =>
          item === 'ellipsis' ? (
            <span key={idx < pageNumbers.length / 2 ? 'ellipsis-left' : 'ellipsis-right'} className="px-1.5 text-textSecondary">
              …
            </span>
          ) : (
            <button
              key={item}
              type="button"
              onClick={() => onPageChange(item)}
              className={`min-w-[28px] h-7 px-2 rounded-lg font-bold transition-all cursor-pointer ${
                item === safePage
                  ? 'bg-primary text-black shadow-fire-sm'
                  : 'bg-elevated border border-borderColor text-textSecondary hover:text-white'
              }`}
            >
              {item}
            </button>
          )
        )}

        <button
          type="button"
          onClick={() => onPageChange(safePage + 1)}
          disabled={safePage >= totalPages}
          className="px-2.5 py-1 rounded-lg bg-elevated border border-borderColor text-textSecondary hover:text-white disabled:opacity-40 cursor-pointer flex items-center gap-1 transition-colors"
          aria-label="Next page"
        >
          Next <ChevronRight size={14} />
        </button>
      </div>
    </div>
  );
}
