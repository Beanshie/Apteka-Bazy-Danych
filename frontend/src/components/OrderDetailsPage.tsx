import { useCallback, useEffect, useState } from 'react';
import { Link, Navigate, useParams } from 'react-router-dom';
import axios from 'axios';
import { useAuth } from '../context/AuthContext';
import { zamowieniaService } from '../services/zamowieniaService';
import { produktyService } from '../services/produktyService';
import { adresyService } from '../services/adresyService';
import { receptyService } from '../services/receptyService';
import { platnosciService } from '../services/platnosciService';
import { klienciService } from '../services/klienciService';
import type {
  StatusZamowienia,
  SzczegolZamowienia,
  Zamowienie,
} from '../types/zamowienie';
import type { Produkt } from '../types/produkt';
import type { AdresKlienta } from '../types/adres_klienta';
import type { Recepta } from '../types/recepta';
import type { Platnosc, StatusPlatnosci } from '../types/platnosc';
import type { Klient } from '../types/klient';
import {
  ORDER_MANAGEMENT_STATUS_OPTIONS,
  ORDER_STATUS_LABELS,
  OrderStatusBadge,
  PAYMENT_STATUS_OPTIONS,
  PlatnoscStatusBadge,
  ReceptaStatusBadge,
  RxBadge,
  STATUS_VARIANT_STYLES,
  resolveEffectivePaymentStatus,
} from './Badges';
import { PaymentModal, normalizeOnlinePaymentMethod } from './PaymentModal';
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog';
import { formatDatePl, formatPaymentMethod, zl } from '../utils/format';

export const OrderDetailsPage: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const { user, loading: authLoading, isAuthenticated } = useAuth();
  const isEmployee = user?.typ_konta === 'PRACOWNIK';

  const [zamowienie, setZamowienie] = useState<Zamowienie | null>(null);
  const [pozycje, setPozycje] = useState<SzczegolZamowienia[]>([]);
  const [produktyMap, setProduktyMap] = useState<Record<number, Produkt>>({});
  const [adres, setAdres] = useState<AdresKlienta | null>(null);
  const [receptyMap, setReceptyMap] = useState<Record<number, Recepta>>({});
  const [platnosc, setPlatnosc] = useState<Platnosc | null>(null);
  const [klient, setKlient] = useState<Klient | null>(null);

  const [draftOrderStatus, setDraftOrderStatus] =
    useState<StatusZamowienia>('NOWE');
  const [draftPaymentStatus, setDraftPaymentStatus] =
    useState<StatusPlatnosci>('OCZEKUJACA');

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [cancelling, setCancelling] = useState(false);
  const [cancelDialogOpen, setCancelDialogOpen] = useState(false);
  const [paymentModalOpen, setPaymentModalOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [saveSuccess, setSaveSuccess] = useState<string | null>(null);

  const load = useCallback(async () => {
    const orderId = Number(id);
    if (!orderId || Number.isNaN(orderId)) {
      setError('Nieprawidłowy identyfikator zamówienia.');
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);
    setActionError(null);
    setSaveSuccess(null);
    try {
      const [orderData, pozycjeData, produktyList] = await Promise.all([
        zamowieniaService.getById(orderId),
        zamowieniaService.getPozycje(orderId),
        produktyService.getAll().catch(() => [] as Produkt[]),
      ]);

      setZamowienie(orderData);
      setDraftOrderStatus(orderData.status_zamowienia);
      setPozycje(pozycjeData);

      const pMap: Record<number, Produkt> = {};
      for (const p of produktyList) {
        pMap[p.id_produktu] = p;
      }
      setProduktyMap(pMap);

      // Pobranie adresu dostawy
      try {
        const adresData = await adresyService.getById(orderData.id_adresu);
        setAdres(adresData);
      } catch {
        setAdres(null);
      }

      // Pobranie płatności powiązanej z zamówieniem
      try {
        const platnosciList = await platnosciService.getAll({
          id_zamowienia: orderData.id_zamowienia,
        });
        const activePayment =
          platnosciList.find((p) => p.status_platnosci === 'OPLACONA') ??
          platnosciList[0] ??
          null;
        setPlatnosc(activePayment);
        setDraftPaymentStatus(activePayment?.status_platnosci ?? 'OCZEKUJACA');
      } catch {
        setPlatnosc(null);
        setDraftPaymentStatus('OCZEKUJACA');
      }

      // Pobranie recept przypisanych do pozycji zamówienia (jeśli występują)
      const rxIds = Array.from(
        new Set(
          pozycjeData
            .map((poz) => poz.id_recepty)
            .filter(
              (rxId): rxId is number => rxId !== null && rxId !== undefined,
            ),
        ),
      );

      if (rxIds.length > 0) {
        const rxEntries = await Promise.all(
          rxIds.map(async (rxId) => {
            try {
              const r = await receptyService.getById(rxId);
              return [rxId, r] as const;
            } catch {
              return null;
            }
          }),
        );
        const rMap: Record<number, Recepta> = {};
        for (const entry of rxEntries) {
          if (entry) rMap[entry[0]] = entry[1];
        }
        setReceptyMap(rMap);
      } else {
        setReceptyMap({});
      }
    } catch (err) {
      console.error(err);
      setError(
        err instanceof Error
          ? err.message
          : 'Nie udało się pobrać szczegółów zamówienia.',
      );
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    load();
  }, [load]);

  // Pobranie danych klienta dla widoku pracownika
  const klientId = zamowienie?.id_klienta;
  useEffect(() => {
    if (!isEmployee || !klientId) {
      return;
    }

    let cancelled = false;
    klienciService
      .getById(klientId)
      .then((data) => {
        if (!cancelled) setKlient(data);
      })
      .catch(() => {
        if (!cancelled) setKlient(null);
      });

    return () => {
      cancelled = true;
    };
  }, [isEmployee, klientId]);

  if (authLoading) {
    return (
      <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-20 flex flex-col items-center justify-center gap-3">
        <div className="w-9 h-9 border-[3px] border-primary border-t-transparent rounded-full animate-spin" />
        <p className="text-sm font-medium text-muted-foreground">
          Sprawdzanie sesji...
        </p>
      </div>
    );
  }

  if (!isAuthenticated || !user) {
    return <Navigate to="/login" replace />;
  }

  const handleClientCancelOrder = async () => {
    if (!zamowienie || zamowienie.status_zamowienia !== 'NOWE') return;
    setCancelling(true);
    setError(null);
    try {
      const updated = await zamowieniaService.cancel(zamowienie.id_zamowienia);
      setZamowienie(updated);
      setDraftOrderStatus(updated.status_zamowienia);
    } catch (err) {
      console.error(err);
      setError('Nie udało się anulować zamówienia.');
    } finally {
      setCancelling(false);
    }
  };

  const handleEmployeeConfirmCancel = async () => {
    if (
      !zamowienie ||
      zamowienie.status_zamowienia === 'ANULOWANE' ||
      zamowienie.status_zamowienia === 'ZREALIZOWANE'
    ) {
      setCancelDialogOpen(false);
      return;
    }

    setCancelling(true);
    setActionError(null);
    setSaveSuccess(null);
    try {
      const updated = await zamowieniaService.cancel(zamowienie.id_zamowienia);
      setZamowienie(updated);
      setDraftOrderStatus(updated.status_zamowienia);

      if (platnosc && platnosc.status_platnosci === 'OCZEKUJACA') {
        try {
          const updatedPayment = await platnosciService.update(
            platnosc.id_platnosci,
            {
              id_zamowienia: platnosc.id_zamowienia,
              metoda_platnosci: platnosc.metoda_platnosci,
              status_platnosci: 'NIEUDANA',
              data_platnosci: platnosc.data_platnosci,
            },
          );
          setPlatnosc(updatedPayment);
          setDraftPaymentStatus(updatedPayment.status_platnosci);
        } catch (paymentErr) {
          console.warn(
            'Nie udało się zaktualizować oczekującej płatności po anulowaniu zamówienia:',
            paymentErr,
          );
        }
      }

      setCancelDialogOpen(false);
      setSaveSuccess('Zamówienie zostało anulowane.');
    } catch (err) {
      console.error(err);
      setCancelDialogOpen(false);
      if (axios.isAxiosError(err)) {
        const st = err.response?.status;
        if (st === 404) {
          setActionError(
            `Nie znaleziono zamówienia nr ${zamowienie.id_zamowienia}.`,
          );
        } else if (st === 409) {
          setActionError(
            `Konflikt podczas anulowania zamówienia nr ${zamowienie.id_zamowienia}.`,
          );
        } else {
          setActionError('Nie udało się anulować zamówienia.');
        }
      } else {
        setActionError('Nie udało się anulować zamówienia.');
      }
    } finally {
      setCancelling(false);
    }
  };

  const handleEmployeeSaveChanges = async () => {
    if (!zamowienie) return;

    const orderChanged =
      draftOrderStatus !== 'ANULOWANE' &&
      draftOrderStatus !== zamowienie.status_zamowienia;
    const currentPaymentStatus: StatusPlatnosci =
      platnosc?.status_platnosci ?? 'OCZEKUJACA';
    const paymentChanged = draftPaymentStatus !== currentPaymentStatus;

    if (!orderChanged && !paymentChanged) return;

    setSaving(true);
    setActionError(null);
    setSaveSuccess(null);

    try {
      if (orderChanged) {
        const updatedOrder = await zamowieniaService.update(
          zamowienie.id_zamowienia,
          {
            id_klienta: zamowienie.id_klienta,
            id_adresu: zamowienie.id_adresu,
            status_zamowienia: draftOrderStatus,
          },
        );
        setZamowienie(updatedOrder);
        setDraftOrderStatus(updatedOrder.status_zamowienia);
      }

      if (paymentChanged) {
        const paidAt = new Date().toISOString();
        if (platnosc) {
          const updatedPayment = await platnosciService.update(
            platnosc.id_platnosci,
            {
              id_zamowienia: platnosc.id_zamowienia,
              metoda_platnosci: platnosc.metoda_platnosci,
              status_platnosci: draftPaymentStatus,
              data_platnosci:
                draftPaymentStatus === 'OPLACONA'
                  ? platnosc.data_platnosci ?? paidAt
                  : platnosc.data_platnosci,
            },
          );
          setPlatnosc(updatedPayment);
          setDraftPaymentStatus(updatedPayment.status_platnosci);
        } else {
          const createdPayment = await platnosciService.create({
            id_zamowienia: zamowienie.id_zamowienia,
            metoda_platnosci: normalizeOnlinePaymentMethod(null),
            status_platnosci: draftPaymentStatus,
            data_platnosci: draftPaymentStatus === 'OPLACONA' ? paidAt : null,
          });
          setPlatnosc(createdPayment);
          setDraftPaymentStatus(createdPayment.status_platnosci);
        }
      }

      setSaveSuccess('Zapisano zmiany w zamówieniu.');
    } catch (err) {
      console.error(err);
      if (axios.isAxiosError(err)) {
        const st = err.response?.status;
        if (st === 400) {
          setActionError(
            'Nie udało się zapisać zmian (400): brak wystarczającego stanu magazynowego, nieważna recepta przy reaktywacji lub nieprawidłowe dane płatności.',
          );
        } else if (st === 404) {
          setActionError(
            `Nie znaleziono zamówienia nr ${zamowienie.id_zamowienia} lub powiązanej płatności.`,
          );
        } else if (st === 409) {
          setActionError(
            `Konflikt podczas aktualizacji zamówienia nr ${zamowienie.id_zamowienia}.`,
          );
        } else {
          setActionError('Błąd serwera podczas zapisywania zmian w zamówieniu.');
        }
      } else {
        setActionError('Nie udało się zapisać zmian w zamówieniu.');
      }
    } finally {
      setSaving(false);
    }
  };

  const handlePaymentSuccess = async () => {
    if (!zamowienie) return;
    const paidAt = new Date().toISOString();

    if (platnosc) {
      const nextMethod = platnosc.metoda_platnosci;
      let updated: Platnosc = {
        ...platnosc,
        status_platnosci: 'OPLACONA',
        data_platnosci: paidAt,
      };
      try {
        updated = await platnosciService.update(platnosc.id_platnosci, {
          id_zamowienia: platnosc.id_zamowienia,
          metoda_platnosci: nextMethod,
          status_platnosci: 'OPLACONA',
          data_platnosci: paidAt,
        });
      } catch (updateErr) {
        console.warn(
          'Nie udało się zaktualizować statusu płatności w API:',
          updateErr,
        );
      }
      setPlatnosc(updated);
      setDraftPaymentStatus(updated.status_platnosci);
    } else {
      const fallbackMethod = normalizeOnlinePaymentMethod(null);
      let created: Platnosc = {
        id_platnosci: 0,
        id_zamowienia: zamowienie.id_zamowienia,
        metoda_platnosci: fallbackMethod,
        status_platnosci: 'OPLACONA',
        data_platnosci: paidAt,
      };
      try {
        created = await platnosciService.create({
          id_zamowienia: zamowienie.id_zamowienia,
          metoda_platnosci: fallbackMethod,
          status_platnosci: 'OPLACONA',
          data_platnosci: paidAt,
        });
      } catch (createErr) {
        console.warn('Nie udało się zapisać płatności w API:', createErr);
      }
      setPlatnosc(created);
      setDraftPaymentStatus(created.status_platnosci);
    }

    setPaymentModalOpen(false);
  };

  if (loading) {
    return (
      <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-20 flex flex-col items-center justify-center gap-3">
        <div className="w-9 h-9 border-[3px] border-primary border-t-transparent rounded-full animate-spin" />
        <p className="text-sm font-medium text-muted-foreground">
          Ładowanie szczegółów zamówienia...
        </p>
      </div>
    );
  }

  if (error || !zamowienie) {
    return (
      <div className="bg-destructive/10 border border-destructive/25 rounded-2xl p-6 text-destructive space-y-3">
        <h3 className="font-semibold">
          Nie udało się wczytać zamówienia {id}
        </h3>
        <p className="text-xs sm:text-sm opacity-90">
          {error ?? 'Zamówienie nie zostało znalezione.'}
        </p>
        <button
          type="button"
          onClick={load}
          className="px-4 py-2 rounded-xl bg-destructive hover:bg-destructive/90 text-destructive-foreground text-xs font-semibold transition-all"
        >
          Spróbuj ponownie
        </button>
      </div>
    );
  }

  if (user.typ_konta === 'KLIENT' && zamowienie.id_klienta !== user.id) {
    return (
      <div className="max-w-lg mx-auto bg-card rounded-2xl shadow-sm border border-border/80 p-8 text-center space-y-4">
        <h2 className="text-lg font-bold text-card-foreground">
          Brak dostępu do tego zamówienia
        </h2>
        <p className="text-sm text-muted-foreground">
          To zamówienie nie należy do Twojego konta klienta.
        </p>
        <Link
          to="/zamowienia"
          className="inline-flex items-center justify-center px-5 py-2.5 rounded-xl bg-primary hover:bg-primary/90 text-primary-foreground text-sm font-medium transition-all"
        >
          Wróć do moich zamówień
        </Link>
      </div>
    );
  }

  const usedRecepty = Object.values(receptyMap);
  const canPayOrder =
    zamowienie.status_zamowienia !== 'ANULOWANE' &&
    (platnosc === null || platnosc.status_platnosci === 'OCZEKUJACA');

  const effectivePaymentStatus = resolveEffectivePaymentStatus(
    zamowienie.status_zamowienia,
    platnosc?.status_platnosci,
  );
  const currentPaymentStatus: StatusPlatnosci =
    platnosc?.status_platnosci ?? 'OCZEKUJACA';
  const hasEmployeeChanges =
    (draftOrderStatus !== 'ANULOWANE' &&
      draftOrderStatus !== zamowienie.status_zamowienia) ||
    draftPaymentStatus !== currentPaymentStatus;
  const canEmployeeCancel =
    zamowienie.status_zamowienia !== 'ANULOWANE' &&
    zamowienie.status_zamowienia !== 'ZREALIZOWANE';

  return (
    <div className="space-y-6">
      {!isEmployee && (
        <PaymentModal
          isOpen={paymentModalOpen}
          amount={Number(zamowienie.suma_calkowita ?? 0)}
          method={platnosc?.metoda_platnosci ?? 'BLIK'}
          onSuccess={handlePaymentSuccess}
          onClose={() => setPaymentModalOpen(false)}
        />
      )}

      {isEmployee && (
        <AlertDialog open={cancelDialogOpen} onOpenChange={setCancelDialogOpen}>
          <AlertDialogContent>
            <AlertDialogHeader>
              <AlertDialogTitle>Anulowanie zamówienia</AlertDialogTitle>
              <AlertDialogDescription>
                Czy na pewno chcesz anulować zamówienie nr{' '}
                {zamowienie.id_zamowienia}?
              </AlertDialogDescription>
            </AlertDialogHeader>
            <AlertDialogFooter>
              <AlertDialogCancel disabled={cancelling}>Wróć</AlertDialogCancel>
              <AlertDialogAction
                disabled={cancelling}
                onClick={handleEmployeeConfirmCancel}
                className="bg-destructive text-destructive-foreground hover:bg-destructive/90"
              >
                {cancelling ? 'Anulowanie...' : 'Anuluj zamówienie'}
              </AlertDialogAction>
            </AlertDialogFooter>
          </AlertDialogContent>
        </AlertDialog>
      )}

      {/* Nagłówek zamówienia */}
      <div className="flex flex-col sm:flex-row sm:items-start justify-between gap-4">
        <div>
          <div className="flex flex-wrap items-center gap-3">
            <h1
              className={
                isEmployee
                  ? 'text-2xl font-bold text-foreground'
                  : 'font-serif text-2xl sm:text-3xl font-semibold text-foreground'
              }
            >
              Zamówienie{' '}
              <span className={isEmployee ? 'font-mono tabular-nums' : 'tabular-nums'}>
                {zamowienie.id_zamowienia}
              </span>
            </h1>
            <OrderStatusBadge status={zamowienie.status_zamowienia} />
          </div>
          <p className="text-xs text-muted-foreground mt-1">
            Złożono:{' '}
            <span className={isEmployee ? 'font-mono tabular-nums' : undefined}>
              {formatDatePl(zamowienie.data_zamowienia)}
            </span>
          </p>
          {isEmployee && (
            <p className="text-sm text-foreground/80 mt-1.5">
              <span className="text-muted-foreground">Klient: </span>
              {klient && klient.id_klienta === zamowienie.id_klienta ? (
                <>
                  <span className="font-semibold text-foreground">
                    {klient.imie} {klient.nazwisko}
                  </span>{' '}
                  <span className="text-muted-foreground">({klient.email})</span>
                </>
              ) : (
                <span className="font-mono text-xs text-muted-foreground">
                  Klient #{zamowienie.id_klienta}
                </span>
              )}
            </p>
          )}
        </div>

        <div className="flex flex-col sm:items-end gap-2.5">
          <div className="sm:text-right">
            <span
              className={
                isEmployee
                  ? 'text-xs font-medium text-muted-foreground'
                  : 'text-xs uppercase tracking-wider font-semibold text-muted-foreground'
              }
            >
              Kwota całkowita
            </span>
            <p
              className={
                isEmployee
                  ? 'text-2xl font-mono font-semibold text-primary tabular-nums'
                  : 'font-serif text-2xl font-semibold text-primary tabular-nums'
              }
            >
              {zl(zamowienie.suma_calkowita)}
            </p>
          </div>

          {!isEmployee &&
            (canPayOrder || zamowienie.status_zamowienia === 'NOWE') && (
              <div className="flex flex-wrap items-center gap-2">
                {canPayOrder && (
                  <button
                    type="button"
                    onClick={() => setPaymentModalOpen(true)}
                    className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-primary hover:bg-primary/90 active:bg-primary/80 text-primary-foreground text-xs font-semibold shadow-sm shadow-primary/20 transition-all"
                  >
                    Opłać zamówienie
                  </button>
                )}
                {zamowienie.status_zamowienia === 'NOWE' && (
                  <button
                    type="button"
                    disabled={cancelling}
                    onClick={handleClientCancelOrder}
                    className="inline-flex items-center gap-2 px-4 py-2 rounded-xl border border-destructive/30 bg-destructive/10 hover:bg-destructive/15 disabled:opacity-50 text-destructive text-xs font-semibold transition-all"
                  >
                    {cancelling ? 'Anulowanie...' : 'Anuluj zamówienie'}
                  </button>
                )}
              </div>
            )}
        </div>
      </div>

      {/* Informacje o adresie, płatności i recepcie */}
      <div className="bg-card rounded-2xl shadow-sm border border-border/80 p-5 sm:p-6">
        <div className="grid grid-cols-1 md:grid-cols-3 gap-4 text-sm">
          <div className="p-4 rounded-xl bg-muted/50 border border-border/70 space-y-1">
            <span className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
              Adres dostawy
            </span>
            {adres ? (
              <div className="text-foreground">
                <p className="font-semibold">
                  ul. {adres.ulica} {adres.numer_domu}
                  {adres.numer_mieszkania ? `/${adres.numer_mieszkania}` : ''}
                </p>
                <p className="text-xs text-muted-foreground">
                  {adres.kod_pocztowy} {adres.miasto}
                </p>
              </div>
            ) : (
              <p className="text-muted-foreground font-mono text-xs">
                ID adresu: {zamowienie.id_adresu}
              </p>
            )}
          </div>

          <div className="p-4 rounded-xl bg-muted/50 border border-border/70 space-y-1">
            <span className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
              Płatność
            </span>
            {platnosc ? (
              <div className="text-foreground space-y-1.5">
                <p className="font-semibold">
                  {formatPaymentMethod(platnosc.metoda_platnosci)}
                </p>
                <div>
                  <PlatnoscStatusBadge status={effectivePaymentStatus} />
                </div>
              </div>
            ) : (
              <div className="space-y-1.5">
                <p className="text-xs text-muted-foreground">
                  Brak zarejestrowanej płatności
                </p>
                <div>
                  <PlatnoscStatusBadge status={effectivePaymentStatus} />
                </div>
              </div>
            )}
          </div>

          <div className="p-4 rounded-xl bg-muted/50 border border-border/70 space-y-1">
            <span className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
              e-Recepta (Rx)
            </span>
            {usedRecepty.length > 0 ? (
              <div className="space-y-1.5">
                {usedRecepty.map((r) => (
                  <div key={r.id_recepty} className="text-foreground space-y-1">
                    <p className="font-mono font-semibold text-xs">
                      Kod: {r.kod_recepty}
                    </p>
                    <ReceptaStatusBadge status={r.status_recepty} />
                  </div>
                ))}
              </div>
            ) : (
              <p className="text-xs text-muted-foreground">
                Zamówienie bez leków na receptę
              </p>
            )}
          </div>
        </div>
      </div>

      {/* Tabela pozycji zamówienia */}
      <div className="bg-card rounded-2xl shadow-sm border border-border/80 overflow-hidden">
        <div className="px-6 py-4 border-b border-border/60 flex items-center justify-between">
          <h3 className="text-base font-bold text-card-foreground">
            Pozycje zamówienia ({pozycje.length})
          </h3>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse">
            <thead>
              <tr
                className={
                  isEmployee
                    ? 'bg-muted border-b border-border text-xs font-medium text-muted-foreground'
                    : 'bg-muted border-b border-border text-xs font-semibold uppercase tracking-wider text-muted-foreground'
                }
              >
                <th className="py-3.5 px-4 sm:px-6">Produkt</th>
                <th className="py-3.5 px-4 sm:px-6">Recepta</th>
                <th className="py-3.5 px-4 sm:px-6 text-center">Ilość</th>
                <th className="py-3.5 px-4 sm:px-6 text-right">Cena jedn.</th>
                <th className="py-3.5 px-4 sm:px-6 text-right">Wartość</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border/60 text-sm">
              {pozycje.map((pozycja) => {
                const prod = produktyMap[pozycja.id_produktu];
                const recepta =
                  pozycja.id_recepty != null
                    ? receptyMap[pozycja.id_recepty]
                    : undefined;
                const wartosc = pozycja.ilosc * pozycja.cena_jednostkowa;

                return (
                  <tr
                    key={pozycja.id_szczegolu}
                    className="hover:bg-muted/50"
                  >
                    <td className="py-4 px-4 sm:px-6">
                      <Link
                        to={`/produkty/${pozycja.id_produktu}`}
                        className="font-semibold text-card-foreground hover:text-primary"
                      >
                        {prod
                          ? prod.nazwa_produktu
                          : `Produkt ${pozycja.id_produktu}`}
                      </Link>
                    </td>
                    <td className="py-4 px-4 sm:px-6 whitespace-nowrap">
                      {pozycja.id_recepty ? (
                        <div className="flex flex-col gap-1 items-start">
                          <RxBadge required={true} />
                          <span className="text-[11px] font-mono text-muted-foreground">
                            {recepta
                              ? `Kod: ${recepta.kod_recepty}`
                              : `Recepta ${pozycja.id_recepty}`}
                          </span>
                        </div>
                      ) : (
                        <RxBadge required={Boolean(prod?.wymaga_recepty)} />
                      )}
                    </td>
                    <td
                      className={`py-4 px-4 sm:px-6 text-center font-medium text-foreground/80 ${
                        isEmployee ? 'font-mono tabular-nums' : 'tabular-nums'
                      }`}
                    >
                      {pozycja.ilosc} szt.
                    </td>
                    <td
                      className={`py-4 px-4 sm:px-6 text-right text-muted-foreground whitespace-nowrap ${
                        isEmployee ? 'font-mono tabular-nums' : 'tabular-nums'
                      }`}
                    >
                      {zl(pozycja.cena_jednostkowa)}
                    </td>
                    <td
                      className={`py-4 px-4 sm:px-6 text-right font-semibold text-card-foreground whitespace-nowrap ${
                        isEmployee ? 'font-mono tabular-nums' : 'tabular-nums'
                      }`}
                    >
                      {zl(wartosc)}
                    </td>
                  </tr>
                );
              })}
            </tbody>
            <tfoot>
              <tr className="bg-muted/60 border-t border-border">
                <td
                  colSpan={4}
                  className="py-4 px-4 sm:px-6 text-right font-semibold text-foreground/80"
                >
                  Razem do zapłaty:
                </td>
                <td
                  className={`py-4 px-4 sm:px-6 text-right text-lg font-bold text-primary whitespace-nowrap ${
                    isEmployee ? 'font-mono tabular-nums' : 'font-serif tabular-nums'
                  }`}
                >
                  {zl(zamowienie.suma_calkowita)}
                </td>
              </tr>
            </tfoot>
          </table>
        </div>
      </div>

      {/* Kompaktowy panel zarządzania zamówieniem — wyłącznie dla pracownika */}
      {isEmployee && (
        <div className="bg-card rounded-2xl shadow-sm border border-border/80 p-5 space-y-4">
          <h3 className="text-base font-bold text-card-foreground">
            Zarządzanie zamówieniem
          </h3>

          {saveSuccess && (
            <div
              className={`border rounded-xl px-4 py-2.5 text-sm flex items-center justify-between gap-4 ${STATUS_VARIANT_STYLES.success.container}`}
            >
              <span>{saveSuccess}</span>
              <button
                type="button"
                onClick={() => setSaveSuccess(null)}
                className="text-xs font-semibold hover:underline whitespace-nowrap"
              >
                Zamknij
              </button>
            </div>
          )}

          {actionError && (
            <div className="bg-destructive/10 border border-destructive/25 rounded-xl px-4 py-2.5 text-sm text-destructive flex items-center justify-between gap-4">
              <span>{actionError}</span>
              <button
                type="button"
                onClick={() => setActionError(null)}
                className="text-xs font-semibold hover:underline whitespace-nowrap"
              >
                Zamknij
              </button>
            </div>
          )}

          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <label
                htmlFor="employee-order-status"
                className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground"
              >
                Status realizacji
              </label>
              <select
                id="employee-order-status"
                value={draftOrderStatus}
                disabled={saving || cancelling}
                onChange={(e) => {
                  setDraftOrderStatus(e.target.value as StatusZamowienia);
                  setSaveSuccess(null);
                }}
                className="w-full px-3.5 py-2 bg-background border border-input rounded-xl text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary disabled:opacity-50"
              >
                {zamowienie.status_zamowienia === 'ANULOWANE' && (
                  <option value="ANULOWANE" disabled>
                    {ORDER_STATUS_LABELS.ANULOWANE}
                  </option>
                )}
                {ORDER_MANAGEMENT_STATUS_OPTIONS.map((opt) => (
                  <option key={opt.value} value={opt.value}>
                    {opt.label}
                  </option>
                ))}
              </select>
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between gap-2">
                <label
                  htmlFor="employee-payment-status"
                  className="block text-xs font-semibold uppercase tracking-wider text-muted-foreground"
                >
                  Status płatności
                </label>
                <span className="text-xs text-muted-foreground">
                  Metoda:{' '}
                  <strong className="font-semibold text-foreground/80">
                    {platnosc
                      ? formatPaymentMethod(platnosc.metoda_platnosci)
                      : 'Brak (domyślnie BLIK)'}
                  </strong>
                </span>
              </div>
              <select
                id="employee-payment-status"
                value={draftPaymentStatus}
                disabled={saving || cancelling}
                onChange={(e) => {
                  setDraftPaymentStatus(e.target.value as StatusPlatnosci);
                  setSaveSuccess(null);
                }}
                className="w-full px-3.5 py-2 bg-background border border-input rounded-xl text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary disabled:opacity-50"
              >
                {PAYMENT_STATUS_OPTIONS.map((opt) => (
                  <option key={opt.value} value={opt.value}>
                    {opt.label}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="flex flex-wrap items-center justify-between gap-3 pt-3 border-t border-border/60">
            <button
              type="button"
              disabled={!hasEmployeeChanges || saving || cancelling}
              onClick={handleEmployeeSaveChanges}
              className="inline-flex items-center justify-center px-5 py-2 rounded-xl bg-primary hover:bg-primary/90 disabled:opacity-50 text-primary-foreground text-sm font-semibold shadow-sm shadow-primary/20 transition-all"
            >
              {saving ? 'Zapisywanie...' : 'Zapisz zmiany'}
            </button>

            <button
              type="button"
              disabled={!canEmployeeCancel || saving || cancelling}
              onClick={() => setCancelDialogOpen(true)}
              className="inline-flex items-center justify-center px-4 py-2 rounded-xl border border-destructive/30 bg-destructive/10 hover:bg-destructive/15 disabled:opacity-40 text-destructive text-sm font-semibold transition-all"
            >
              {cancelling ? 'Anulowanie...' : 'Anuluj zamówienie'}
            </button>
          </div>
        </div>
      )}
    </div>
  );
};
