import type { StatusZamowienia } from '../types/zamowienie';
import type { StatusRecepty } from '../types/recepta';
import type { StatusPlatnosci } from '../types/platnosc';
import {
  EFFECTIVE_PAYMENT_STATUS_LABELS,
  ORDER_STATUS_LABELS,
  PAYMENT_STATUS_LABELS,
  resolveEffectivePaymentStatus,
  type EffectivePaymentStatus,
} from '../lib/statusLabels';

export {
  EFFECTIVE_PAYMENT_STATUS_LABELS,
  EFFECTIVE_PAYMENT_STATUS_OPTIONS,
  ORDER_MANAGEMENT_STATUS_OPTIONS,
  ORDER_STATUS_LABELS,
  ORDER_STATUS_OPTIONS,
  PAYMENT_STATUS_LABELS,
  PAYMENT_STATUS_OPTIONS,
  resolveEffectivePaymentStatus,
  type EffectivePaymentStatus,
} from '../lib/statusLabels';

export const RxBadge = ({
  required,
  compact = false,
}: {
  required: boolean;
  compact?: boolean;
}) =>
  required ? (
    <span className="inline-flex items-center px-2.5 py-1 rounded-md text-xs font-semibold bg-purple-50 text-purple-700 border border-purple-200 whitespace-nowrap">
      {compact ? 'Rx' : 'Rx - Wymagana'}
    </span>
  ) : (
    <span className="inline-flex items-center px-2.5 py-1 rounded-md text-xs font-medium bg-slate-100 text-slate-600 border border-slate-200 whitespace-nowrap">
      {compact ? 'OTC' : 'Bez recepty (OTC)'}
    </span>
  );

export const StockBadge = ({
  qty,
  showExactCount = false,
  compact = false,
}: {
  qty: number;
  showExactCount?: boolean;
  compact?: boolean;
}) => {
  const [style, dot, label] = compact
    ? qty <= 0
      ? ['bg-red-50 text-red-700 border-red-200', 'bg-red-500', '0 szt.']
      : qty < 10
        ? [
            'bg-amber-50 text-amber-700 border-amber-200',
            'bg-amber-500',
            `${qty} szt.`,
          ]
        : [
            'bg-emerald-50 text-emerald-700 border-emerald-200',
            'bg-emerald-500',
            `${qty} szt.`,
          ]
    : qty <= 0
      ? [
          'bg-rose-50 text-rose-700 border-rose-200',
          'bg-rose-500',
          showExactCount ? 'Niedostępny (0 szt.)' : 'Niedostępny',
        ]
      : qty < 10
        ? [
            'bg-amber-50 text-amber-700 border-amber-200',
            'bg-amber-500',
            showExactCount ? `Ostatnie ${qty} szt.` : 'Ostatnie sztuki',
          ]
        : [
            'bg-emerald-50 text-emerald-700 border-emerald-200',
            'bg-emerald-500',
            showExactCount ? `Dostępny (${qty} szt.)` : 'Dostępny',
          ];

  return (
    <span
      className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-xs font-medium border whitespace-nowrap ${style}`}
    >
      <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${dot}`} />
      {label}
    </span>
  );
};

const ORDER_STATUS_STYLES: Record<StatusZamowienia, { style: string; dot: string }> = {
  NOWE: {
    style: 'bg-sky-50 text-sky-700 border-sky-200',
    dot: 'bg-sky-500',
  },
  OPLACONE: {
    style: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    dot: 'bg-emerald-500',
  },
  W_REALIZACJI: {
    style: 'bg-amber-50 text-amber-700 border-amber-200',
    dot: 'bg-amber-500',
  },
  WYSLANE: {
    style: 'bg-amber-50 text-amber-700 border-amber-200',
    dot: 'bg-amber-500',
  },
  ZREALIZOWANE: {
    style: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    dot: 'bg-emerald-500',
  },
  ANULOWANE: {
    style: 'bg-rose-50 text-rose-700 border-rose-200',
    dot: 'bg-rose-500',
  },
};

export const OrderStatusBadge = ({
  status,
  isPaid,
}: {
  status: StatusZamowienia;
  isPaid?: boolean;
  compact?: boolean;
}) => {
  const isAwaitingPayment = status === 'NOWE' && isPaid === false;
  const visual = isAwaitingPayment
    ? {
        style: 'bg-amber-50 text-amber-700 border-amber-200',
        dot: 'bg-amber-500',
      }
    : ORDER_STATUS_STYLES[status] ?? {
        style: 'bg-slate-100 text-slate-600 border-slate-200',
        dot: 'bg-slate-400',
      };

  const label = isAwaitingPayment
    ? PAYMENT_STATUS_LABELS.OCZEKUJACA
    : ORDER_STATUS_LABELS[status] ?? status;

  return (
    <span
      className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-xs font-semibold border whitespace-nowrap ${visual.style}`}
    >
      <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${visual.dot}`} />
      {label}
    </span>
  );
};

const RECEPTA_STATUS_CONFIG: Record<
  StatusRecepty,
  { style: string; dot: string; label: string }
> = {
  NOWA: {
    style: 'bg-sky-50 text-sky-700 border-sky-200',
    dot: 'bg-sky-500',
    label: 'Nowa',
  },
  ZWERYFIKOWANA: {
    style: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    dot: 'bg-emerald-500',
    label: 'Zweryfikowana',
  },
  ZREALIZOWANA: {
    style: 'bg-teal-50 text-teal-700 border-teal-200',
    dot: 'bg-teal-500',
    label: 'Zrealizowana',
  },
  ODRZUCONA: {
    style: 'bg-rose-50 text-rose-700 border-rose-200',
    dot: 'bg-rose-500',
    label: 'Odrzucona',
  },
};

export const ReceptaStatusBadge = ({ status }: { status: StatusRecepty }) => {
  const cfg = RECEPTA_STATUS_CONFIG[status] ?? {
    style: 'bg-slate-100 text-slate-600 border-slate-200',
    dot: 'bg-slate-400',
    label: status,
  };

  return (
    <span className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-xs font-semibold border whitespace-nowrap ${cfg.style}`}>
      <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${cfg.dot}`} />
      {cfg.label}
    </span>
  );
};

const PLATNOSC_STATUS_STYLES: Record<
  EffectivePaymentStatus,
  { style: string; dot: string }
> = {
  OCZEKUJACA: {
    style: 'bg-amber-50 text-amber-700 border-amber-200',
    dot: 'bg-amber-500',
  },
  OPLACONA: {
    style: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    dot: 'bg-emerald-500',
  },
  NIEUDANA: {
    style: 'bg-rose-50 text-rose-700 border-rose-200',
    dot: 'bg-rose-500',
  },
  ZWROCONA: {
    style: 'bg-slate-100 text-slate-700 border-slate-300',
    dot: 'bg-slate-500',
  },
  ANULOWANA: {
    style: 'bg-slate-100 text-slate-600 border-slate-200',
    dot: 'bg-slate-400',
  },
};

export const PlatnoscStatusBadge = ({
  status,
  orderStatus,
}: {
  status: EffectivePaymentStatus | StatusPlatnosci;
  orderStatus?: StatusZamowienia;
  compact?: boolean;
}) => {
  const effectiveStatus: EffectivePaymentStatus =
    orderStatus !== undefined && status !== 'ANULOWANA'
      ? resolveEffectivePaymentStatus(orderStatus, status)
      : status;

  const visual = PLATNOSC_STATUS_STYLES[effectiveStatus] ?? {
    style: 'bg-slate-100 text-slate-600 border-slate-200',
    dot: 'bg-slate-400',
  };

  const label = EFFECTIVE_PAYMENT_STATUS_LABELS[effectiveStatus] ?? effectiveStatus;

  return (
    <span
      className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-xs font-semibold border whitespace-nowrap ${visual.style}`}
    >
      <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${visual.dot}`} />
      {label}
    </span>
  );
};
