import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { Link, Navigate } from 'react-router-dom';
import axios from 'axios';
import { useCart, type CartItem } from '../context/CartContext';
import { useAuth } from '../context/AuthContext';
import { adresyService } from '../services/adresyService';
import { receptyService } from '../services/receptyService';
import { zamowieniaService } from '../services/zamowieniaService';
import { platnosciService } from '../services/platnosciService';
import type { AdresKlienta } from '../types/adres_klienta';
import type { Zamowienie } from '../types/zamowienie';
import type { Platnosc, StatusPlatnosci } from '../types/platnosc';
import {
  OrderStatusBadge,
  PlatnoscStatusBadge,
  RxBadge,
  STATUS_VARIANT_STYLES,
} from './Badges';
import { PaymentModal } from './PaymentModal';
import { formatPaymentMethod, zl } from '../utils/format';

type DeliveryMethod = 'KURIER' | 'PACZKOMAT' | 'ODBIOR_OSOBISTY';
type MixedFulfillment = 'pickup_all' | 'split';

interface CheckoutResult {
  orders: Zamowienie[];
  payments: Platnosc[];
  paymentStatus: StatusPlatnosci;
  deliverySummary: string;
}

const METODY_PLATNOSCI = [
  { value: 'BLIK', label: 'BLIK', desc: 'Szybka płatność 6-cyfrowym kodem BLIK' },
  { value: 'KARTA', label: 'Karta płatnicza', desc: 'Visa / Mastercard' },
  { value: 'PRZELEW', label: 'Szybki przelew', desc: 'Szybki przelew bankowy' },
  { value: 'PRZY_ODBIORZE', label: 'Przy odbiorze', desc: 'Płatność gotówką lub kartą przy odbiorze' },
] as const;

const RX_CODE_REGEX = /^\d{4}$/;
const PESEL_REGEX = /^\d{11}$/;

export const CheckoutPage: React.FC = () => {
  const { user, loading: authLoading, isAuthenticated, isKlient } = useAuth();
  const { items, count, total, clear } = useCart();

  const [adresy, setAdresy] = useState<AdresKlienta[]>([]);
  const [loadingAdresy, setLoadingAdresy] = useState(true);
  const [selectedAdresId, setSelectedAdresId] = useState<number | 'new'>('new');

  // Sposób dostawy
  const [otcDeliveryMethod, setOtcDeliveryMethod] = useState<DeliveryMethod>('KURIER');
  const [mixedMode, setMixedMode] = useState<MixedFulfillment>('pickup_all');
  const [splitDeliveryMethod, setSplitDeliveryMethod] = useState<'KURIER' | 'PACZKOMAT'>('KURIER');
  const [paczkomatKod, setPaczkomatKod] = useState('');

  // Formularz nowego adresu (zapisywany po cichu przy składaniu zamówienia)
  const [ulica, setUlica] = useState('');
  const [numerDomu, setNumerDomu] = useState('');
  const [numerMieszkania, setNumerMieszkania] = useState('');
  const [kodPocztowy, setKodPocztowy] = useState('');
  const [miasto, setMiasto] = useState('');
  const [saveAddressToAccount, setSaveAddressToAccount] = useState(true);

  // Recepta (Rx)
  const [kodRecepty, setKodRecepty] = useState('');
  const [kodReceptyTouched, setKodReceptyTouched] = useState(false);
  const [peselPacjenta, setPeselPacjenta] = useState('');

  // Płatność
  const [metodaPlatnosci, setMetodaPlatnosci] = useState<string>('BLIK');

  // Stan wysyłki, bramki płatności i potwierdzenia
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [checkoutResult, setCheckoutResult] = useState<CheckoutResult | null>(null);
  const [paymentModalOpen, setPaymentModalOpen] = useState(false);

  const rxItems = useMemo(
    () => items.filter((item) => Boolean(item.produkt.wymaga_recepty)),
    [items],
  );
  const otcItems = useMemo(
    () => items.filter((item) => !item.produkt.wymaga_recepty),
    [items],
  );
  const hasRx = rxItems.length > 0;
  const hasOtc = otcItems.length > 0;

  const activeDeliveryMethod: DeliveryMethod = useMemo(() => {
    if (!hasRx) return otcDeliveryMethod;
    if (hasRx && !hasOtc) return 'ODBIOR_OSOBISTY';
    return mixedMode === 'split' ? splitDeliveryMethod : 'ODBIOR_OSOBISTY';
  }, [hasRx, hasOtc, otcDeliveryMethod, mixedMode, splitDeliveryMethod]);

  const needsAddressSection = activeDeliveryMethod !== 'ODBIOR_OSOBISTY';
  const isPaczkomatSelected = activeDeliveryMethod === 'PACZKOMAT';

  const loadAdresy = useCallback(async () => {
    if (!user || !isKlient) return;
    setLoadingAdresy(true);
    try {
      const list = await adresyService.getAll({ id_klienta: user.id });
      setAdresy(list);
      if (list.length > 0) {
        setSelectedAdresId(list[0].id_adresu);
      } else {
        setSelectedAdresId('new');
      }
    } catch (err) {
      console.error(err);
      setAdresy([]);
      setSelectedAdresId('new');
    } finally {
      setLoadingAdresy(false);
    }
  }, [user, isKlient]);

  useEffect(() => {
    loadAdresy();
  }, [loadAdresy]);

  if (authLoading) {
    return (
      <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-20 flex flex-col items-center justify-center gap-3">
        <div className="w-9 h-9 border-[3px] border-primary border-t-transparent rounded-full animate-spin" />
        <p className="text-sm font-medium text-muted-foreground">Sprawdzanie sesji...</p>
      </div>
    );
  }

  if (!isAuthenticated || !user) {
    return <Navigate to="/login" replace />;
  }

  if (!isKlient) {
    return (
      <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-16 text-center space-y-3">
        <p className="text-foreground font-medium">
          Składanie zamówień jest dostępne wyłącznie dla kont klientów.
        </p>
        <Link to="/" className="inline-block text-sm font-medium text-primary hover:underline">
          Wróć do sklepu
        </Link>
      </div>
    );
  }

  const handlePaymentSuccess = async () => {
    if (!checkoutResult) return;

    const paidAt = new Date().toISOString();
    await Promise.all(
      checkoutResult.payments.map((p) =>
        platnosciService
          .update(p.id_platnosci, {
            id_zamowienia: p.id_zamowienia,
            metoda_platnosci: p.metoda_platnosci,
            status_platnosci: 'OPLACONA',
            data_platnosci: paidAt,
          })
          .catch((updateErr) => {
            console.warn('Nie udało się zaktualizować statusu płatności w API:', updateErr);
          }),
      ),
    );

    setCheckoutResult((prev) =>
      prev ? { ...prev, paymentStatus: 'OPLACONA' } : prev,
    );
    setPaymentModalOpen(false);
  };

  // Widok po utworzeniu zamówienia (ciemny modal bramki płatności lub ekran potwierdzenia)
  if (checkoutResult) {
    const primaryOrder = checkoutResult.orders[0];
    const isSplit = checkoutResult.orders.length > 1;
    const totalOrderSum = checkoutResult.orders.reduce(
      (sum, order) => sum + Number(order.suma_calkowita ?? 0),
      0,
    );
    const orderNumbersLabel = checkoutResult.orders
      .map((o) => `${o.id_zamowienia}`)
      .join(', ');
    const detailsPath = isSplit
      ? '/zamowienia'
      : `/zamowienia/${primaryOrder.id_zamowienia}`;
    const canPayOnlineNow = checkoutResult.paymentStatus === 'OCZEKUJACA';

    const handleReopenPaymentModal = () => {
      if (metodaPlatnosci === 'PRZY_ODBIORZE') {
        setMetodaPlatnosci('BLIK');
      }
      setPaymentModalOpen(true);
    };

    return (
      <>
        <PaymentModal
          isOpen={paymentModalOpen}
          amount={totalOrderSum}
          method={metodaPlatnosci}
          onSuccess={handlePaymentSuccess}
          onClose={() => setPaymentModalOpen(false)}
          showPayLaterButton
        />

        {/* Ekran potwierdzenia zamówienia */}
        <div className="max-w-xl mx-auto bg-card rounded-2xl shadow-sm border border-border/80 p-8 text-center space-y-6">
          <div className="space-y-1.5">
            <h2 className="text-2xl font-bold text-card-foreground">
              Zamówienie zostało złożone
            </h2>
            <p className="text-sm text-muted-foreground">
              {isSplit ? 'Nr zamówień:' : 'Nr zamówienia:'}{' '}
              <span className="font-mono font-bold text-card-foreground">
                {orderNumbersLabel}
              </span>
            </p>
            {isSplit && (
              <p className="text-xs text-muted-foreground">
                Zamówienie {checkoutResult.orders[0].id_zamowienia} obejmuje leki na receptę (odbiór w aptece), a zamówienie {checkoutResult.orders[1].id_zamowienia} produkty bez recepty.
              </p>
            )}
          </div>

          {/* Oba statusy wyraźnie obok siebie */}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-left">
            <div className="p-3.5 rounded-xl bg-muted/50 border border-border/80 space-y-2">
              <p className="text-[11px] font-semibold uppercase tracking-wider text-muted-foreground">
                Status płatności
              </p>
              <div>
                <PlatnoscStatusBadge status={checkoutResult.paymentStatus} />
              </div>
              {canPayOnlineNow && (
                <button
                  type="button"
                  onClick={handleReopenPaymentModal}
                  className="w-full mt-1 inline-flex items-center justify-center px-3.5 py-2 rounded-xl bg-foreground hover:bg-foreground/90 text-background text-xs font-semibold transition-all"
                >
                  Zapłać teraz
                </button>
              )}
            </div>
            <div className="p-3.5 rounded-xl bg-muted/50 border border-border/80 space-y-2">
              <p className="text-[11px] font-semibold uppercase tracking-wider text-muted-foreground">
                Status realizacji
              </p>
              <div>
                <OrderStatusBadge status={primaryOrder.status_zamowienia} />
              </div>
            </div>
          </div>

          <div className="bg-muted/50 rounded-xl p-4 border border-border/80 text-sm space-y-2 text-left">
            <div className="flex justify-between gap-4 text-muted-foreground">
              <span>Sposób odbioru / dostawy:</span>
              <span className="font-semibold text-foreground text-right">
                {checkoutResult.deliverySummary}
              </span>
            </div>
            <div className="flex justify-between text-muted-foreground">
              <span>Metoda płatności:</span>
              <span className="font-semibold text-foreground">
                {formatPaymentMethod(metodaPlatnosci)}
              </span>
            </div>
            <div className="flex justify-between text-muted-foreground pt-2 border-t border-border">
              <span>Suma całkowita:</span>
              <span className="font-bold text-primary">{zl(totalOrderSum)}</span>
            </div>
          </div>

          {/* Dokładnie dwa przyciski akcji */}
          <div className="pt-1 flex flex-wrap items-center justify-center gap-3">
            <Link
              to={detailsPath}
              className="inline-flex items-center justify-center gap-2 px-6 py-2.5 bg-primary hover:bg-primary/90 text-primary-foreground font-semibold text-sm rounded-xl transition-all shadow-sm shadow-primary/20"
            >
              Szczegóły zamówienia
            </Link>
            <Link
              to="/"
              className="inline-flex items-center justify-center gap-2 px-6 py-2.5 border border-border hover:bg-muted/50 text-foreground/80 font-medium text-sm rounded-xl transition-all"
            >
              Wróć do sklepu
            </Link>
          </div>
        </div>
      </>
    );
  }

  if (items.length === 0) {
    return (
      <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-16 text-center">
        <p className="text-foreground font-medium">Twój koszyk jest pusty</p>
        <Link to="/" className="inline-block mt-4 text-sm font-medium text-primary hover:underline">
          Wróć do sklepu
        </Link>
      </div>
    );
  }

  const isRxCodeValid = RX_CODE_REGEX.test(kodRecepty);
  const isPeselValid = PESEL_REGEX.test(peselPacjenta);
  const showRxCodeError = hasRx && kodReceptyTouched && !isRxCodeValid;
  const isRxIncomplete = hasRx && (!isRxCodeValid || !isPeselValid);

  const resolveOrderAddressId = async (): Promise<number> => {
    if (needsAddressSection) {
      if (selectedAdresId !== 'new') {
        return selectedAdresId;
      }
      if (!ulica.trim() || !numerDomu.trim() || !kodPocztowy.trim() || !miasto.trim()) {
        throw new Error('Wypełnij wszystkie wymagane pola adresu dostawy.');
      }
      const created = await adresyService.create({
        id_klienta: user.id,
        ulica: ulica.trim(),
        numer_domu: numerDomu.trim(),
        numer_mieszkania: numerMieszkania.trim() ? numerMieszkania.trim() : null,
        kod_pocztowy: kodPocztowy.trim(),
        miasto: miasto.trim(),
      });
      if (saveAddressToAccount) {
        setAdresy((prev) => [...prev, created]);
      }
      return created.id_adresu;
    }

    if (adresy.length > 0) {
      return adresy[0].id_adresu;
    }

    const pickupAdres = await adresyService.create({
      id_klienta: user.id,
      ulica: 'Odbiór osobisty w aptece',
      numer_domu: '1',
      numer_mieszkania: null,
      kod_pocztowy: '00-000',
      miasto: 'Apteka',
    });
    setAdresy((prev) => [...prev, pickupAdres]);
    return pickupAdres.id_adresu;
  };

  const createSingleOrder = async (
    orderItems: CartItem[],
    idAdresu: number,
    idRecepty: number | null,
  ): Promise<{ order: Zamowienie; payment: Platnosc | null }> => {
    const naglowek = await zamowieniaService.create({
      id_klienta: user.id,
      id_adresu: idAdresu,
      status_zamowienia: 'NOWE',
    });

    try {
      for (const { produkt, ilosc } of orderItems) {
        await zamowieniaService.addPozycja(naglowek.id_zamowienia, {
          id_produktu: produkt.id_produktu,
          ilosc,
          id_recepty: produkt.wymaga_recepty ? idRecepty : null,
        });
      }
    } catch (itemErr) {
      await zamowieniaService.delete(naglowek.id_zamowienia).catch(() => {});
      throw itemErr;
    }

    const fullOrder = await zamowieniaService.getById(naglowek.id_zamowienia);

    let payment: Platnosc | null = null;
    try {
      payment = await platnosciService.create({
        id_zamowienia: fullOrder.id_zamowienia,
        metoda_platnosci: metodaPlatnosci,
        status_platnosci: 'OCZEKUJACA',
      });
    } catch (paymentErr) {
      console.warn('Nie udało się zarejestrować rekordu płatności:', paymentErr);
    }

    return { order: fullOrder, payment };
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);

    if (hasRx) {
      setKodReceptyTouched(true);
      if (!RX_CODE_REGEX.test(kodRecepty)) {
        setError('Kod e-recepty musi składać się dokładnie z 4 cyfr.');
        return;
      }
      if (!PESEL_REGEX.test(peselPacjenta)) {
        setError('Podaj poprawny 11-cyfrowy numer PESEL pacjenta wymagany dla recepty.');
        return;
      }
    }

    setSubmitting(true);
    try {
      const finalAdresId = await resolveOrderAddressId();

      let idRecepty: number | null = null;
      if (hasRx) {
        const existingRecepty = await receptyService.getAll({
          id_klienta: user.id,
          kod_recepty: kodRecepty,
        });
        const validExisting = existingRecepty.find(
          (r) => r.status_recepty === 'NOWA' || r.status_recepty === 'ZWERYFIKOWANA',
        );

        if (validExisting) {
          idRecepty = validExisting.id_recepty;
        } else {
          const nowaRecepta = await receptyService.create({
            id_klienta: user.id,
            kod_recepty: kodRecepty,
            pesel_pacjenta: peselPacjenta,
            status_recepty: 'NOWA',
          });
          idRecepty = nowaRecepta.id_recepty;
        }
      }

      let orders: Zamowienie[];
      let payments: Platnosc[];
      let deliverySummary: string;

      if (hasRx && hasOtc && mixedMode === 'split') {
        const rxRes = await createSingleOrder(rxItems, finalAdresId, idRecepty);
        let otcRes: { order: Zamowienie; payment: Platnosc | null };
        try {
          otcRes = await createSingleOrder(otcItems, finalAdresId, null);
        } catch (splitErr) {
          await zamowieniaService.delete(rxRes.order.id_zamowienia).catch(() => {});
          throw splitErr;
        }
        orders = [rxRes.order, otcRes.order];
        payments = [rxRes.payment, otcRes.payment].filter(
          (p): p is Platnosc => p !== null,
        );
        const otcLabel =
          splitDeliveryMethod === 'PACZKOMAT'
            ? `Paczkomat${paczkomatKod.trim() ? ` (${paczkomatKod.trim()})` : ''}`
            : 'Kurier';
        deliverySummary = `Apteka (Rx) + ${otcLabel} (bez recepty)`;
      } else {
        const singleRes = await createSingleOrder(items, finalAdresId, idRecepty);
        orders = [singleRes.order];
        payments = singleRes.payment ? [singleRes.payment] : [];
        deliverySummary =
          activeDeliveryMethod === 'ODBIOR_OSOBISTY'
            ? 'Odbiór osobisty w aptece'
            : activeDeliveryMethod === 'PACZKOMAT'
              ? `Paczkomat / Punkt odbioru${paczkomatKod.trim() ? ` (${paczkomatKod.trim()})` : ''}`
              : 'Kurier';
      }

      clear();
      setCheckoutResult({
        orders,
        payments,
        paymentStatus: 'OCZEKUJACA',
        deliverySummary,
      });

      const isOnlinePayment = metodaPlatnosci !== 'PRZY_ODBIORZE';
      setPaymentModalOpen(isOnlinePayment);
    } catch (err) {
      if (axios.isAxiosError(err)) {
        const status = err.response?.status;
        if (status === 400) {
          setError(
            'Błąd walidacji zamówienia (400): brak wystarczającego stanu magazynowego, nieprawidłowa recepta lub błędne dane wejściowe.',
          );
        } else if (status === 404) {
          setError('Nie znaleziono powiązanego rekordu (klienta, adresu, produktu lub recepty).');
        } else if (status === 409) {
          setError('Konflikt danych (409) — sprawdź poprawność wprowadzonych danych.');
        } else {
          setError('Wystąpił błąd serwera podczas składania zamówienia.');
        }
      } else {
        setError(err instanceof Error ? err.message : 'Nieznany błąd podczas składania zamówienia.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  let sectionStep = 1;
  const deliveryStep = sectionStep++;
  const addressStep = needsAddressSection ? sectionStep++ : null;
  const rxStep = hasRx ? sectionStep++ : null;
  const paymentStep = sectionStep++;

  return (
    <form onSubmit={handleSubmit} className="grid lg:grid-cols-[1fr_360px] gap-6 items-start">
      <div className="space-y-6">
        <div className="flex items-center justify-between">
          <div>
            <h1 className="text-2xl font-bold text-foreground">Finalizacja zamówienia</h1>
            <p className="text-xs text-muted-foreground mt-0.5">
              Klient: {user.imie} {user.nazwisko} ({user.identyfikator})
            </p>
          </div>
          <Link to="/koszyk" className="text-xs font-medium text-primary hover:underline">
            ← Wróć do koszyka
          </Link>
        </div>

        {error && (
          <div className="bg-destructive/10 border border-destructive/25 rounded-2xl p-4 text-xs sm:text-sm text-destructive">
            {error}
          </div>
        )}

        {/* Sekcja sposobu dostawy / odbioru */}
        <section className="bg-card rounded-2xl shadow-sm border border-border/80 p-6 space-y-4">
          <h3 className="text-base font-bold text-card-foreground">
            {deliveryStep}. Sposób dostawy
          </h3>

          {!hasRx && (
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
              {[
                {
                  value: 'KURIER' as const,
                  label: 'Kurier',
                  desc: 'Dostawa pod wskazany adres',
                },
                {
                  value: 'PACZKOMAT' as const,
                  label: 'Paczkomat / Punkt odbioru',
                  desc: 'Odbiór w wybranym punkcie',
                },
                {
                  value: 'ODBIOR_OSOBISTY' as const,
                  label: 'Odbiór osobisty w aptece',
                  desc: 'Bezpłatnie (0,00 zł)',
                },
              ].map((opt) => (
                <label
                  key={opt.value}
                  className={`flex items-start gap-3 p-3.5 rounded-xl border cursor-pointer transition-all ${
                    otcDeliveryMethod === opt.value
                      ? 'border-primary bg-secondary/60'
                      : 'border-border hover:bg-muted/50'
                  }`}
                >
                  <input
                    type="radio"
                    name="otc_delivery"
                    value={opt.value}
                    checked={otcDeliveryMethod === opt.value}
                    onChange={() => setOtcDeliveryMethod(opt.value)}
                    className="mt-1 accent-primary"
                  />
                  <div>
                    <p className="text-sm font-semibold text-card-foreground">{opt.label}</p>
                    <p className="text-xs text-muted-foreground">{opt.desc}</p>
                  </div>
                </label>
              ))}
            </div>
          )}

          {hasRx && !hasOtc && (
            <div className="flex items-start gap-3 p-4 rounded-xl border border-primary bg-secondary/60">
              <input
                type="radio"
                checked
                readOnly
                className="mt-1 accent-primary"
              />
              <div>
                <p className="text-sm font-semibold text-card-foreground">
                  Odbiór osobisty w aptece (0,00 zł)
                </p>
                <p className="text-xs text-muted-foreground mt-0.5">
                  Leki na receptę mogą zostać odebrane wyłącznie osobiście w aptece.
                </p>
              </div>
            </div>
          )}

          {hasRx && hasOtc && (
            <div className="space-y-4">
              <p
                className={`text-xs border rounded-xl p-3 ${STATUS_VARIANT_STYLES.purple.container}`}
              >
                Twój koszyk zawiera zarówno leki na receptę (Rx), jak i produkty bez recepty.
                Leki na receptę mogą zostać odebrane wyłącznie osobiście w aptece.
              </p>

              <div className="space-y-2.5">
                <label
                  className={`flex items-start gap-3 p-3.5 rounded-xl border cursor-pointer transition-all ${
                    mixedMode === 'pickup_all'
                      ? 'border-primary bg-secondary/60'
                      : 'border-border hover:bg-muted/50'
                  }`}
                >
                  <input
                    type="radio"
                    name="mixed_mode"
                    checked={mixedMode === 'pickup_all'}
                    onChange={() => setMixedMode('pickup_all')}
                    className="mt-1 accent-primary"
                  />
                  <div>
                    <p className="text-sm font-semibold text-card-foreground">
                      Odbiorę całe zamówienie osobiście w aptece
                    </p>
                  </div>
                </label>

                <label
                  className={`flex items-start gap-3 p-3.5 rounded-xl border cursor-pointer transition-all ${
                    mixedMode === 'split'
                      ? 'border-primary bg-secondary/60'
                      : 'border-border hover:bg-muted/50'
                  }`}
                >
                  <input
                    type="radio"
                    name="mixed_mode"
                    checked={mixedMode === 'split'}
                    onChange={() => setMixedMode('split')}
                    className="mt-1 accent-primary"
                  />
                  <div>
                    <p className="text-sm font-semibold text-card-foreground">
                      Leki na receptę odbiorę w aptece, a pozostałe produkty chcę z dostawą
                    </p>
                  </div>
                </label>
              </div>

              {mixedMode === 'split' && (
                <div className="pt-3 border-t border-border/60 space-y-2.5">
                  <p className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
                    Dostawa dla produktów bez recepty
                  </p>
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                    {[
                      { value: 'KURIER' as const, label: 'Kurier', desc: 'Dostawa pod wskazany adres' },
                      {
                        value: 'PACZKOMAT' as const,
                        label: 'Paczkomat / Punkt odbioru',
                        desc: 'Odbiór w wybranym punkcie',
                      },
                    ].map((opt) => (
                      <label
                        key={opt.value}
                        className={`flex items-start gap-3 p-3.5 rounded-xl border cursor-pointer transition-all ${
                          splitDeliveryMethod === opt.value
                            ? 'border-primary bg-secondary/60'
                            : 'border-border hover:bg-muted/50'
                        }`}
                      >
                        <input
                          type="radio"
                          name="split_delivery"
                          value={opt.value}
                          checked={splitDeliveryMethod === opt.value}
                          onChange={() => setSplitDeliveryMethod(opt.value)}
                          className="mt-1 accent-primary"
                        />
                        <div>
                          <p className="text-sm font-semibold text-card-foreground">{opt.label}</p>
                          <p className="text-xs text-muted-foreground">{opt.desc}</p>
                        </div>
                      </label>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}

          {isPaczkomatSelected && (
            <div className="pt-2">
              <label
                htmlFor="paczkomat_kod"
                className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground mb-1.5"
              >
                Kod paczkomatu / punktu odbioru
              </label>
              <input
                id="paczkomat_kod"
                type="text"
                maxLength={30}
                value={paczkomatKod}
                onChange={(e) => setPaczkomatKod(e.target.value)}
                placeholder="np. KRA01M"
                className="w-full sm:max-w-xs px-3.5 py-2 bg-background border border-input rounded-xl text-sm font-mono text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary"
              />
            </div>
          )}
        </section>

        {/* Adres dostawy */}
        {needsAddressSection && addressStep !== null && (
          <section className="bg-card rounded-2xl shadow-sm border border-border/80 p-6 space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold text-card-foreground">
                {addressStep}. Adres dostawy
              </h3>
              {adresy.length > 0 && selectedAdresId !== 'new' && (
                <button
                  type="button"
                  onClick={() => setSelectedAdresId('new')}
                  className="text-xs font-semibold text-primary hover:underline"
                >
                  + Dodaj nowy adres
                </button>
              )}
            </div>

            {loadingAdresy ? (
              <p className="text-xs text-muted-foreground">Pobieranie zapisanych adresów...</p>
            ) : (
              <div className="space-y-3">
                {adresy.map((adres) => (
                  <label
                    key={adres.id_adresu}
                    className={`flex items-start gap-3 p-3.5 rounded-xl border cursor-pointer transition-all ${
                      selectedAdresId === adres.id_adresu
                        ? 'border-primary bg-secondary/60'
                        : 'border-border hover:bg-muted/50'
                    }`}
                  >
                    <input
                      type="radio"
                      name="adres"
                      checked={selectedAdresId === adres.id_adresu}
                      onChange={() => setSelectedAdresId(adres.id_adresu)}
                      className="mt-1 accent-primary"
                    />
                    <div className="text-sm">
                      <p className="font-semibold text-card-foreground">
                        ul. {adres.ulica} {adres.numer_domu}
                        {adres.numer_mieszkania ? `/${adres.numer_mieszkania}` : ''}
                      </p>
                      <p className="text-xs text-muted-foreground">
                        {adres.kod_pocztowy} {adres.miasto}
                      </p>
                    </div>
                  </label>
                ))}

                {selectedAdresId === 'new' && (
                  <div className="p-4 rounded-xl bg-muted/50 border border-border/80 space-y-4">
                    <div className="flex items-center justify-between">
                      <span className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
                        Nowy adres dostawy
                      </span>
                      {adresy.length > 0 && (
                        <button
                          type="button"
                          onClick={() => setSelectedAdresId(adresy[0].id_adresu)}
                          className="text-xs text-muted-foreground hover:text-foreground"
                        >
                          Wybierz zapisany adres
                        </button>
                      )}
                    </div>

                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                      <div className="sm:col-span-2">
                        <label className="block text-xs font-medium text-muted-foreground mb-1">
                          Ulica *
                        </label>
                        <input
                          type="text"
                          required
                          maxLength={100}
                          value={ulica}
                          onChange={(e) => setUlica(e.target.value)}
                          placeholder="np. Floriańska"
                          className="w-full px-3 py-2 bg-card border border-input rounded-xl text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary"
                        />
                      </div>
                      <div>
                        <label className="block text-xs font-medium text-muted-foreground mb-1">
                          Nr domu *
                        </label>
                        <input
                          type="text"
                          required
                          maxLength={10}
                          value={numerDomu}
                          onChange={(e) => setNumerDomu(e.target.value)}
                          placeholder="np. 12A"
                          className="w-full px-3 py-2 bg-card border border-input rounded-xl text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary"
                        />
                      </div>
                    </div>

                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                      <div>
                        <label className="block text-xs font-medium text-muted-foreground mb-1">
                          Nr mieszkania
                        </label>
                        <input
                          type="text"
                          maxLength={10}
                          value={numerMieszkania}
                          onChange={(e) => setNumerMieszkania(e.target.value)}
                          placeholder="opcjonalnie"
                          className="w-full px-3 py-2 bg-card border border-input rounded-xl text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary"
                        />
                      </div>
                      <div>
                        <label className="block text-xs font-medium text-muted-foreground mb-1">
                          Kod pocztowy *
                        </label>
                        <input
                          type="text"
                          required
                          maxLength={10}
                          value={kodPocztowy}
                          onChange={(e) => setKodPocztowy(e.target.value)}
                          placeholder="31-155"
                          className="w-full px-3 py-2 bg-card border border-input rounded-xl text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary"
                        />
                      </div>
                      <div>
                        <label className="block text-xs font-medium text-muted-foreground mb-1">
                          Miasto *
                        </label>
                        <input
                          type="text"
                          required
                          maxLength={50}
                          value={miasto}
                          onChange={(e) => setMiasto(e.target.value)}
                          placeholder="Kraków"
                          className="w-full px-3 py-2 bg-card border border-input rounded-xl text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary"
                        />
                      </div>
                    </div>

                    <label className="inline-flex items-center gap-2 text-xs text-foreground/80 cursor-pointer select-none pt-1">
                      <input
                        type="checkbox"
                        checked={saveAddressToAccount}
                        onChange={(e) => setSaveAddressToAccount(e.target.checked)}
                        className="accent-primary rounded"
                      />
                      <span>Zapisz ten adres na moim koncie</span>
                    </label>
                  </div>
                )}
              </div>
            )}
          </section>
        )}

        {/* Dane e-Recepty (Rx) */}
        {hasRx && rxStep !== null && (
          <section className="bg-card rounded-2xl shadow-sm border border-border/80 p-6 space-y-4">
            <div className="flex items-center justify-between gap-2">
              <div>
                <h3 className="text-base font-bold text-card-foreground">
                  {rxStep}. Dane e-Recepty (wymagane dla leków Rx)
                </h3>
                <p className="text-xs text-muted-foreground">
                  Podaj 4-cyfrowy kod e-recepty oraz PESEL pacjenta.
                </p>
              </div>
              <RxBadge required={true} />
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <div>
                <label
                  htmlFor="kod_recepty"
                  className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground mb-1.5"
                >
                  Kod e-recepty (4 cyfry) *
                </label>
                <input
                  id="kod_recepty"
                  type="text"
                  inputMode="numeric"
                  pattern="\d{4}"
                  required
                  minLength={4}
                  maxLength={4}
                  value={kodRecepty}
                  onChange={(e) =>
                    setKodRecepty(e.target.value.replace(/\D/g, '').slice(0, 4))
                  }
                  onBlur={() => setKodReceptyTouched(true)}
                  placeholder="1234"
                  className={`w-full px-3.5 py-2.5 bg-background border rounded-xl text-sm font-mono tracking-widest text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 ${
                    showRxCodeError
                      ? 'border-destructive focus:border-destructive'
                      : 'border-input focus:border-primary'
                  }`}
                />
                {showRxCodeError && (
                  <p className="text-xs text-destructive mt-1">
                    Kod e-recepty musi składać się dokładnie z 4 cyfr.
                  </p>
                )}
              </div>

              <div>
                <label
                  htmlFor="pesel_pacjenta"
                  className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground mb-1.5"
                >
                  PESEL pacjenta (11 cyfr) *
                </label>
                <input
                  id="pesel_pacjenta"
                  type="text"
                  inputMode="numeric"
                  required
                  minLength={11}
                  maxLength={11}
                  value={peselPacjenta}
                  onChange={(e) =>
                    setPeselPacjenta(e.target.value.replace(/\D/g, '').slice(0, 11))
                  }
                  placeholder="90010112345"
                  className="w-full px-3.5 py-2.5 bg-background border border-input rounded-xl text-sm font-mono text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary"
                />
              </div>
            </div>
          </section>
        )}

        {/* Metoda płatności */}
        <section className="bg-card rounded-2xl shadow-sm border border-border/80 p-6 space-y-4">
          <h3 className="text-base font-bold text-card-foreground">
            {paymentStep}. Metoda płatności
          </h3>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            {METODY_PLATNOSCI.map((m) => (
              <label
                key={m.value}
                className={`flex items-start gap-3 p-3.5 rounded-xl border cursor-pointer transition-all ${
                  metodaPlatnosci === m.value
                    ? 'border-primary bg-secondary/60'
                    : 'border-border hover:bg-muted/50'
                }`}
              >
                <input
                  type="radio"
                  name="metoda_platnosci"
                  value={m.value}
                  checked={metodaPlatnosci === m.value}
                  onChange={() => setMetodaPlatnosci(m.value)}
                  className="mt-1 accent-primary"
                />
                <div>
                  <p className="text-sm font-semibold text-card-foreground">{m.label}</p>
                  <p className="text-xs text-muted-foreground">{m.desc}</p>
                </div>
              </label>
            ))}
          </div>
        </section>
      </div>

      {/* Podsumowanie zamówienia */}
      <aside className="bg-card rounded-2xl shadow-sm border border-border/80 p-6 space-y-4 lg:sticky lg:top-24">
        <h3 className="text-lg font-bold text-card-foreground">Podsumowanie zamówienia</h3>

        <div className="divide-y divide-border/60 max-h-72 overflow-y-auto pr-1">
          {items.map(({ produkt, ilosc }) => (
            <div key={produkt.id_produktu} className="py-3 flex justify-between items-start gap-3 text-sm">
              <div className="space-y-1">
                <p className="font-medium text-card-foreground leading-snug">{produkt.nazwa_produktu}</p>
                <div className="flex items-center gap-2">
                  <span className="text-xs text-muted-foreground">
                    {ilosc} × {zl(produkt.cena)}
                  </span>
                  {produkt.wymaga_recepty && <RxBadge required={true} />}
                </div>
              </div>
              <span className="font-semibold text-card-foreground whitespace-nowrap">
                {zl(ilosc * produkt.cena)}
              </span>
            </div>
          ))}
        </div>

        <div className="space-y-2 pt-3 border-t border-border/60 text-sm">
          <div className="flex justify-between text-muted-foreground">
            <span>Liczba sztuk</span>
            <span>{count}</span>
          </div>
          <div className="flex justify-between text-muted-foreground">
            <span>Odbiór / dostawa</span>
            <span className="font-medium text-foreground">
              {hasRx && hasOtc && mixedMode === 'split'
                ? 'Apteka (Rx) + Dostawa'
                : activeDeliveryMethod === 'ODBIOR_OSOBISTY'
                  ? 'W aptece (0,00 zł)'
                  : activeDeliveryMethod === 'PACZKOMAT'
                    ? 'Paczkomat'
                    : 'Kurier'}
            </span>
          </div>
          <div className="flex justify-between items-baseline pt-2 border-t border-border/60">
            <span className="font-medium text-foreground/80">Do zapłaty</span>
            <span className="text-xl font-bold text-card-foreground">{zl(total)}</span>
          </div>
        </div>

        {isRxIncomplete && (
          <p
            className={`text-xs border rounded-xl p-3 ${STATUS_VARIANT_STYLES.warning.container}`}
          >
            Uzupełnij 4-cyfrowy kod e-recepty oraz 11-cyfrowy PESEL pacjenta, aby złożyć zamówienie.
          </p>
        )}

        <button
          type="submit"
          disabled={submitting || isRxIncomplete}
          className="w-full inline-flex items-center justify-center gap-2 px-4 py-3 bg-primary hover:bg-primary/90 active:bg-primary/80 disabled:opacity-50 text-primary-foreground font-semibold text-sm rounded-xl transition-all shadow-sm hover:shadow-md shadow-primary/20"
        >
          {submitting && (
            <span className="w-4 h-4 border-2 border-primary-foreground border-t-transparent rounded-full animate-spin" />
          )}
          <span>
            {submitting ? 'Składanie zamówienia...' : 'Potwierdź i złóż zamówienie'}
          </span>
        </button>
      </aside>
    </form>
  );
};
