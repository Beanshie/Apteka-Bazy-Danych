export const zl = (n: number) => n.toFixed(2).replace('.', ',') + ' zł';

export const formatPaymentMethod = (method: string): string => {
  const normalized = method.trim().toUpperCase();
  switch (normalized) {
    case 'BLIK':
      return 'BLIK';
    case 'KARTA':
    case 'KARTA_PLATNICZA':
    case 'KARTA PŁATNICZA':
      return 'Karta płatnicza';
    case 'PRZELEW':
    case 'SZYBKI_PRZELEW':
    case 'PRZELEW_ONLINE':
      return 'Szybki przelew';
    case 'PRZY_ODBIORZE':
      return 'Przy odbiorze';
    default:
      return method;
  }
};

export const formatDatePl = (iso: string, month: 'long' | 'short' = 'long') => {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return d.toLocaleString('pl-PL', {
    year: 'numeric',
    month,
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  });
};

export const formatDateCompactPl = (iso: string): string => {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(d.getDate())}.${pad(d.getMonth() + 1)}.${d.getFullYear()}, ${pad(d.getHours())}:${pad(d.getMinutes())}`;
};

export const formatDateShortPl = (iso: string): string => {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(d.getDate())}.${pad(d.getMonth() + 1)}.${d.getFullYear()}`;
};

export const formatPhonePl = (phone: string | null | undefined): string => {
  if (!phone) return '';
  const trimmed = phone.trim();
  const digits = trimmed.replace(/\D/g, '');
  if (digits.length === 9) {
    return digits.replace(/(\d{3})(\d{3})(\d{3})/, '$1 $2 $3');
  }
  if (digits.length === 11 && digits.startsWith('48')) {
    return `+48 ${digits.slice(2).replace(/(\d{3})(\d{3})(\d{3})/, '$1 $2 $3')}`;
  }
  return trimmed;
};
