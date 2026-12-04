import type { ReactNode } from 'react';
import { cn } from '../lib/utils';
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

export type StatusBadgeVariant =
  | 'success'
  | 'warning'
  | 'info'
  | 'purple'
  | 'destructive'
  | 'neutral';

export const STATUS_VARIANT_STYLES: Record<
  StatusBadgeVariant,
  { container: string; dot: string; text: string }
> = {
  success: {
    container: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    dot: 'bg-emerald-500',
    text: 'text-emerald-600',
  },
  warning: {
    container: 'bg-amber-50 text-amber-700 border-amber-200',
    dot: 'bg-amber-500',
    text: 'text-amber-600',
  },
  info: {
    container: 'bg-sky-50 text-sky-700 border-sky-200',
    dot: 'bg-sky-500',
    text: 'text-sky-700',
  },
  purple: {
    container: 'bg-purple-50 text-purple-700 border-purple-200',
    dot: 'bg-purple-500',
    text: 'text-purple-700',
  },
  destructive: {
    container: 'bg-destructive/10 text-destructive border-destructive/25',
    dot: 'bg-destructive',
    text: 'text-destructive',
  },
  neutral: {
    container: 'bg-muted text-muted-foreground border-border',
    dot: 'bg-muted-foreground',
    text: 'text-muted-foreground',
  },
};

export interface StatusBadgeProps {
  variant: StatusBadgeVariant;
  children: ReactNode;
  dot?: boolean;
  size?: 'default' | 'sm';
  title?: string;
  className?: string;
}

export const StatusBadge = ({
  variant,
  children,
  dot = false,
  size = 'default',
  title,
  className,
}: StatusBadgeProps) => {
  const visual = STATUS_VARIANT_STYLES[variant];
  const sizeClass =
    size === 'sm'
      ? 'px-1.5 py-0.5 rounded text-[11px] leading-none'
      : 'px-2.5 py-1 rounded-md text-xs';

  return (
    <span
      title={title}
      className={cn(
        'inline-flex items-center gap-1.5 font-semibold border whitespace-nowrap',
        sizeClass,
        visual.container,
        className,
      )}
    >
      {dot && <span className={cn('w-1.5 h-1.5 rounded-full shrink-0', visual.dot)} />}
      {children}
    </span>
  );
};

export const RxBadge = ({
  required,
  compact = false,
  size = 'default',
  title,
  className,
}: {
  required: boolean;
  compact?: boolean;
  size?: 'default' | 'sm';
  title?: string;
  className?: string;
}) => (
  <StatusBadge
    variant={required ? 'purple' : 'neutral'}
    size={size}
    title={title}
    className={cn(required ? 'font-semibold' : 'font-medium', className)}
  >
    {required
      ? compact
        ? 'Rx'
        : 'Rx - Wymagana'
      : compact
        ? 'OTC'
        : 'Bez recepty (OTC)'}
  </StatusBadge>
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
  const variant: StatusBadgeVariant =
    qty <= 0 ? 'destructive' : qty < 10 ? 'warning' : 'success';

  const label = compact
    ? qty <= 0
      ? '0 szt.'
      : `${qty} szt.`
    : qty <= 0
      ? showExactCount
        ? 'Niedostępny (0 szt.)'
        : 'Niedostępny'
      : qty < 10
        ? showExactCount
          ? `Ostatnie ${qty} szt.`
          : 'Ostatnie sztuki'
        : showExactCount
          ? `Dostępny (${qty} szt.)`
          : 'Dostępny';

  return (
    <StatusBadge variant={variant} dot className="font-medium">
      {label}
    </StatusBadge>
  );
};

const ORDER_STATUS_VARIANTS: Record<StatusZamowienia, StatusBadgeVariant> = {
  NOWE: 'info',
  OPLACONE: 'success',
  W_REALIZACJI: 'warning',
  WYSLANE: 'warning',
  ZREALIZOWANE: 'success',
  ANULOWANE: 'destructive',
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
  const variant: StatusBadgeVariant = isAwaitingPayment
    ? 'warning'
    : ORDER_STATUS_VARIANTS[status] ?? 'neutral';

  const label = isAwaitingPayment
    ? PAYMENT_STATUS_LABELS.OCZEKUJACA
    : ORDER_STATUS_LABELS[status] ?? status;

  return (
    <StatusBadge variant={variant} dot>
      {label}
    </StatusBadge>
  );
};

const RECEPTA_STATUS_CONFIG: Record<
  StatusRecepty,
  { variant: StatusBadgeVariant; label: string }
> = {
  NOWA: { variant: 'info', label: 'Nowa' },
  ZWERYFIKOWANA: { variant: 'success', label: 'Zweryfikowana' },
  ZREALIZOWANA: { variant: 'success', label: 'Zrealizowana' },
  ODRZUCONA: { variant: 'destructive', label: 'Odrzucona' },
};

export const ReceptaStatusBadge = ({ status }: { status: StatusRecepty }) => {
  const cfg = RECEPTA_STATUS_CONFIG[status] ?? {
    variant: 'neutral' as StatusBadgeVariant,
    label: status,
  };

  return (
    <StatusBadge variant={cfg.variant} dot>
      {cfg.label}
    </StatusBadge>
  );
};

const PLATNOSC_STATUS_VARIANTS: Record<EffectivePaymentStatus, StatusBadgeVariant> = {
  OCZEKUJACA: 'warning',
  OPLACONA: 'success',
  NIEUDANA: 'destructive',
  ZWROCONA: 'neutral',
  ANULOWANA: 'neutral',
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

  const variant: StatusBadgeVariant =
    PLATNOSC_STATUS_VARIANTS[effectiveStatus] ?? 'neutral';

  const label = EFFECTIVE_PAYMENT_STATUS_LABELS[effectiveStatus] ?? effectiveStatus;

  return (
    <StatusBadge variant={variant} dot>
      {label}
    </StatusBadge>
  );
};
