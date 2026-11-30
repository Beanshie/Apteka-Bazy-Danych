import type { StatusZamowienia } from '../types/zamowienie';
import type { StatusPlatnosci } from '../types/platnosc';

export type EffectivePaymentStatus = StatusPlatnosci | 'ANULOWANA';

export const ORDER_STATUS_LABELS: Record<StatusZamowienia, string> = {
  NOWE: 'Przyjęte',
  OPLACONE: 'Opłacone',
  W_REALIZACJI: 'W realizacji',
  WYSLANE: 'W dostawie',
  ZREALIZOWANE: 'Zrealizowane',
  ANULOWANE: 'Anulowane',
};

export const ORDER_STATUS_OPTIONS: { value: StatusZamowienia; label: string }[] = [
  { value: 'NOWE', label: ORDER_STATUS_LABELS.NOWE },
  { value: 'OPLACONE', label: ORDER_STATUS_LABELS.OPLACONE },
  { value: 'W_REALIZACJI', label: ORDER_STATUS_LABELS.W_REALIZACJI },
  { value: 'WYSLANE', label: ORDER_STATUS_LABELS.WYSLANE },
  { value: 'ZREALIZOWANE', label: ORDER_STATUS_LABELS.ZREALIZOWANE },
  { value: 'ANULOWANE', label: ORDER_STATUS_LABELS.ANULOWANE },
];

export const ORDER_MANAGEMENT_STATUS_OPTIONS: {
  value: Exclude<StatusZamowienia, 'ANULOWANE'>;
  label: string;
}[] = [
  { value: 'NOWE', label: ORDER_STATUS_LABELS.NOWE },
  { value: 'OPLACONE', label: ORDER_STATUS_LABELS.OPLACONE },
  { value: 'W_REALIZACJI', label: ORDER_STATUS_LABELS.W_REALIZACJI },
  { value: 'WYSLANE', label: ORDER_STATUS_LABELS.WYSLANE },
  { value: 'ZREALIZOWANE', label: ORDER_STATUS_LABELS.ZREALIZOWANE },
];

export const PAYMENT_STATUS_LABELS: Record<StatusPlatnosci, string> = {
  OCZEKUJACA: 'Oczekuje',
  OPLACONA: 'Opłacona',
  NIEUDANA: 'Nieudana',
  ZWROCONA: 'Zwrócona',
};

export const EFFECTIVE_PAYMENT_STATUS_LABELS: Record<EffectivePaymentStatus, string> = {
  ...PAYMENT_STATUS_LABELS,
  ANULOWANA: 'Anulowana',
};

export const PAYMENT_STATUS_OPTIONS: { value: StatusPlatnosci; label: string }[] = [
  { value: 'OCZEKUJACA', label: PAYMENT_STATUS_LABELS.OCZEKUJACA },
  { value: 'OPLACONA', label: PAYMENT_STATUS_LABELS.OPLACONA },
  { value: 'NIEUDANA', label: PAYMENT_STATUS_LABELS.NIEUDANA },
  { value: 'ZWROCONA', label: PAYMENT_STATUS_LABELS.ZWROCONA },
];

export const EFFECTIVE_PAYMENT_STATUS_OPTIONS: {
  value: EffectivePaymentStatus;
  label: string;
}[] = [
  ...PAYMENT_STATUS_OPTIONS,
  { value: 'ANULOWANA', label: EFFECTIVE_PAYMENT_STATUS_LABELS.ANULOWANA },
];

export const resolveEffectivePaymentStatus = (
  orderStatus: StatusZamowienia | undefined,
  paymentStatus: StatusPlatnosci | null | undefined,
): EffectivePaymentStatus => {
  if (orderStatus === 'ANULOWANE') {
    if (paymentStatus === 'OPLACONA' || paymentStatus === 'ZWROCONA') {
      return 'ZWROCONA';
    }
    return 'ANULOWANA';
  }
  return paymentStatus ?? 'OCZEKUJACA';
};
