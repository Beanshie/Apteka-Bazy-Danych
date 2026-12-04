import { useEffect, useState, type FormEvent } from 'react';
import { formatPaymentMethod, zl } from '../utils/format';

export type OnlinePaymentMethod = 'BLIK' | 'KARTA' | 'PRZELEW';

const MOCK_BANKS = [
  'PKO Bank Polski',
  'mBank',
  'ING Bank Śląski',
  'Santander Bank Polska',
  'Bank Pekao',
] as const;

const BLIK_REGEX = /^\d{6}$/;

const formatCardNumber = (raw: string) => {
  const digits = raw.replace(/\D/g, '').slice(0, 16);
  return digits.replace(/(\d{4})(?=\d)/g, '$1 ');
};

const formatExpiry = (raw: string) => {
  const digits = raw.replace(/\D/g, '').slice(0, 4);
  if (digits.length <= 2) return digits;
  return `${digits.slice(0, 2)}/${digits.slice(2)}`;
};

export const normalizeOnlinePaymentMethod = (
  method?: string | null,
): OnlinePaymentMethod => {
  const normalized = (method ?? '').trim().toUpperCase();
  if (
    normalized === 'KARTA' ||
    normalized === 'KARTA_PLATNICZA' ||
    normalized === 'KARTA PŁATNICZA'
  ) {
    return 'KARTA';
  }
  if (
    normalized === 'PRZELEW' ||
    normalized === 'SZYBKI_PRZELEW' ||
    normalized === 'PRZELEW_ONLINE'
  ) {
    return 'PRZELEW';
  }
  return 'BLIK';
};

export interface PaymentModalProps {
  isOpen: boolean;
  amount: number;
  method: string;
  onSuccess: () => Promise<void> | void;
  onClose: () => void;
  showPayLaterButton?: boolean;
}

export const PaymentModal: React.FC<PaymentModalProps> = ({
  isOpen,
  amount,
  method,
  onSuccess,
  onClose,
  showPayLaterButton = false,
}) => {
  const [blikCode, setBlikCode] = useState('');
  const [cardNumber, setCardNumber] = useState('');
  const [cardExpiry, setCardExpiry] = useState('');
  const [cardCvv, setCardCvv] = useState('');
  const [selectedBank, setSelectedBank] = useState<string>(MOCK_BANKS[0]);
  const [isProcessing, setIsProcessing] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (isOpen) {
      setError(null);
    }
  }, [isOpen]);

  if (!isOpen) return null;

  const activeMethod = normalizeOnlinePaymentMethod(method);
  const title = formatPaymentMethod(activeMethod);

  const handleClose = () => {
    if (isProcessing) return;
    setError(null);
    onClose();
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (isProcessing) return;
    setError(null);

    if (activeMethod === 'BLIK') {
      if (!BLIK_REGEX.test(blikCode)) {
        setError('Wprowadź poprawny 6-cyfrowy kod BLIK.');
        return;
      }
    } else if (activeMethod === 'KARTA') {
      const digits = cardNumber.replace(/\D/g, '');
      if (digits.length < 16) {
        setError('Wprowadź 16-cyfrowy numer karty.');
        return;
      }
      if (!/^\d{2}\/\d{2}$/.test(cardExpiry)) {
        setError('Podaj datę ważności w formacie MM/RR.');
        return;
      }
      if (!/^\d{3}$/.test(cardCvv)) {
        setError('Podaj 3-cyfrowy kod CVV.');
        return;
      }
    }

    setIsProcessing(true);
    try {
      await new Promise((resolve) => setTimeout(resolve, 1000));
      await onSuccess();
    } finally {
      setIsProcessing(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 bg-foreground/75 backdrop-blur-sm flex items-center justify-center p-4">
      <form
        onSubmit={handleSubmit}
        className="dark w-full max-w-md bg-card text-card-foreground rounded-2xl border border-border shadow-2xl overflow-hidden"
      >
        <div className="px-6 py-4 border-b border-border space-y-3">
          <button
            type="button"
            disabled={isProcessing}
            onClick={handleClose}
            className="inline-flex items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-card-foreground disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
          >
            <span aria-hidden="true">←</span>
            <span>Powrót</span>
          </button>
          <div className="flex items-baseline justify-between gap-3">
            <h3 className="text-lg font-bold text-card-foreground leading-tight">
              {title}
            </h3>
            <span className="text-lg font-bold text-primary whitespace-nowrap">
              {zl(amount)}
            </span>
          </div>
        </div>

        <div className="p-6 space-y-5">
          {error && (
            <div className="bg-destructive/15 border border-destructive/40 rounded-xl p-3 text-xs text-destructive">
              {error}
            </div>
          )}

          {activeMethod === 'BLIK' && (
            <div className="space-y-2">
              <label
                htmlFor="blik_code"
                className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground"
              >
                Kod BLIK (6 cyfr)
              </label>
              <input
                id="blik_code"
                type="text"
                inputMode="numeric"
                maxLength={6}
                disabled={isProcessing}
                value={blikCode}
                onChange={(e) =>
                  setBlikCode(e.target.value.replace(/\D/g, '').slice(0, 6))
                }
                placeholder="000 000"
                className="w-full px-4 py-3 bg-muted border border-input rounded-xl text-center text-xl font-mono tracking-[0.35em] text-foreground placeholder:text-muted-foreground focus:outline-none focus:border-primary focus:ring-2 focus:ring-ring/25"
              />
            </div>
          )}

          {activeMethod === 'KARTA' && (
            <div className="space-y-3.5">
              <div>
                <label
                  htmlFor="card_number"
                  className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground mb-1.5"
                >
                  Numer karty
                </label>
                <input
                  id="card_number"
                  type="text"
                  inputMode="numeric"
                  maxLength={19}
                  disabled={isProcessing}
                  value={cardNumber}
                  onChange={(e) => setCardNumber(formatCardNumber(e.target.value))}
                  placeholder="4000 1234 5678 9010"
                  className="w-full px-3.5 py-2.5 bg-muted border border-input rounded-xl text-sm font-mono text-foreground placeholder:text-muted-foreground focus:outline-none focus:border-primary"
                />
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label
                    htmlFor="card_expiry"
                    className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground mb-1.5"
                  >
                    Data ważności
                  </label>
                  <input
                    id="card_expiry"
                    type="text"
                    inputMode="numeric"
                    maxLength={5}
                    disabled={isProcessing}
                    value={cardExpiry}
                    onChange={(e) => setCardExpiry(formatExpiry(e.target.value))}
                    placeholder="12/29"
                    className="w-full px-3.5 py-2.5 bg-muted border border-input rounded-xl text-sm font-mono text-foreground placeholder:text-muted-foreground focus:outline-none focus:border-primary"
                  />
                </div>
                <div>
                  <label
                    htmlFor="card_cvv"
                    className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground mb-1.5"
                  >
                    CVV
                  </label>
                  <input
                    id="card_cvv"
                    type="password"
                    inputMode="numeric"
                    maxLength={3}
                    disabled={isProcessing}
                    value={cardCvv}
                    onChange={(e) =>
                      setCardCvv(e.target.value.replace(/\D/g, '').slice(0, 3))
                    }
                    placeholder="123"
                    className="w-full px-3.5 py-2.5 bg-muted border border-input rounded-xl text-sm font-mono text-foreground placeholder:text-muted-foreground focus:outline-none focus:border-primary"
                  />
                </div>
              </div>
            </div>
          )}

          {activeMethod === 'PRZELEW' && (
            <div className="space-y-2.5">
              <label
                htmlFor="mock_bank"
                className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground"
              >
                Wybierz bank
              </label>
              <select
                id="mock_bank"
                disabled={isProcessing}
                value={selectedBank}
                onChange={(e) => setSelectedBank(e.target.value)}
                className="w-full px-3.5 py-2.5 bg-muted border border-input rounded-xl text-sm text-foreground focus:outline-none focus:border-primary"
              >
                {MOCK_BANKS.map((bank) => (
                  <option key={bank} value={bank}>
                    {bank}
                  </option>
                ))}
              </select>
            </div>
          )}

          <div className="space-y-2.5 pt-2">
            <button
              type="submit"
              disabled={isProcessing}
              className="w-full inline-flex items-center justify-center gap-2 px-4 py-3 bg-primary hover:bg-primary/90 active:bg-primary/80 disabled:opacity-60 text-primary-foreground font-bold text-sm rounded-xl transition-all"
            >
              {isProcessing && (
                <span className="w-4 h-4 border-2 border-primary-foreground border-t-transparent rounded-full animate-spin" />
              )}
              <span>
                {isProcessing ? 'Autoryzacja płatności...' : 'Zapłać teraz'}
              </span>
            </button>

            {showPayLaterButton && (
              <button
                type="button"
                disabled={isProcessing}
                onClick={handleClose}
                className="w-full py-2 text-xs font-medium text-muted-foreground hover:text-card-foreground disabled:opacity-40 transition-colors"
              >
                Zapłać później
              </button>
            )}
          </div>
        </div>
      </form>
    </div>
  );
};
