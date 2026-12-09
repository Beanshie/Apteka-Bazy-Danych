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
  { container: string; text: string }
> = {
  success: {
    container: 'bg-status-success/12 text-status-success border-status-success/25',
    text: 'text-status-success',
  },
  warning: {
    container: 'bg-status-warning/14 text-status-warning border-status-warning/30',
    text: 'text-status-warning',
  },
  info: {
    container: 'bg-status-info/12 text-status-info border-status-info/25',
    text: 'text-status-info',
  },
  purple: {
    container: 'bg-status-rx/12 text-status-rx border-status-rx/25',
    text: 'text-status-rx',
  },
  destructive: {
    container: 'bg-status-error/12 text-status-error border-status-error/25',
    text: 'text-status-error',
  },
  neutral: {
    container: 'bg-status-neutral/12 text-status-neutral border-status-neutral/25',
    text: 'text-status-neutral',
  },
};

export interface StatusBadgeProps {
  variant: StatusBadgeVariant;
  children: ReactNode;
  size?: 'default' | 'sm';
  title?: string;
  className?: string;
}

export const StatusBadge = ({
  variant,
  children,
  size = 'default',
  title,
  className,
}: StatusBadgeProps) => {
  const visual = STATUS_VARIANT_STYLES[variant];
  const sizeClass =
    size === 'sm'
      ? 'px-2 py-0.5 text-[11px] leading-none'
      : 'px-2.5 py-0.5 text-xs';

  return (
    <span
      title={title}
      data-status-variant={variant}
      className={cn(
        'status-badge inline-flex items-center rounded-full font-medium border whitespace-nowrap',
        sizeClass,
        visual.container,
        className,
      )}
    >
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
        : 'Rx — wymagana'
      : compact
        ? 'OTC'
        : 'Bez recepty (OTC)'}
  </StatusBadge>
);

export const StockBadge = ({
  qty,
  showExactCount = false,
  compact = false,
  className,
}: {
  qty: number;
  showExactCount?: boolean;
  compact?: boolean;
  className?: string;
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
    <StatusBadge variant={variant} className={cn('font-medium', className)}>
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
    <StatusBadge variant={variant}>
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
    <StatusBadge variant={cfg.variant}>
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
    <StatusBadge variant={variant}>
      {label}
    </StatusBadge>
  );
};
