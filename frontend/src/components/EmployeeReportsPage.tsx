import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { zamowieniaService } from '../services/zamowieniaService';
import { produktyService } from '../services/produktyService';
import { klienciService } from '../services/klienciService';
import { receptyService } from '../services/receptyService';
import { kategorieService } from '../services/kategorieService';
import { platnosciService } from '../services/platnosciService';
import type { StatusZamowienia, Zamowienie } from '../types/zamowienie';
import type { Produkt } from '../types/produkt';
import type { Klient } from '../types/klient';
import type { Recepta, StatusRecepty } from '../types/recepta';
import type { Kategoria } from '../types/kategoria';
import type { Platnosc } from '../types/platnosc';
import {
  EFFECTIVE_PAYMENT_STATUS_LABELS,
  EFFECTIVE_PAYMENT_STATUS_OPTIONS,
  ORDER_STATUS_LABELS,
  ORDER_STATUS_OPTIONS,
  OrderStatusBadge,
  PlatnoscStatusBadge,
  ReceptaStatusBadge,
  STATUS_VARIANT_STYLES,
  StockBadge,
  resolveEffectivePaymentStatus,
} from './Badges';
import { formatDateCompactPl, zl } from '../utils/format';

type DateRangeKey = '7d' | '30d' | 'month' | 'all';

const DATE_RANGE_OPTIONS: { key: DateRangeKey; label: string }[] = [
  { key: '7d', label: 'Ostatnie 7 dni' },
  { key: '30d', label: 'Ostatnie 30 dni' },
  { key: 'month', label: 'Ten miesiąc' },
  { key: 'all', label: 'Wszystkie' },
];

const RECEPTA_STATUSES: StatusRecepty[] = [
  'NOWA',
  'ZWERYFIKOWANA',
  'ZREALIZOWANA',
  'ODRZUCONA',
];

const PAID_ORDER_STATUSES: StatusZamowienia[] = [
  'OPLACONE',
  'W_REALIZACJI',
  'WYSLANE',
  'ZREALIZOWANE',
];

const escapeCsvCell = (value: string | number): string => {
  const str = String(value);
  if (str.includes(';') || str.includes('"') || str.includes('\n')) {
    return `"${str.replace(/"/g, '""')}"`;
  }
  return str;
};

export const EmployeeReportsPage: React.FC = () => {
  const [zamowienia, setZamowienia] = useState<Zamowienie[]>([]);
  const [produkty, setProdukty] = useState<Produkt[]>([]);
  const [klienci, setKlienci] = useState<Klient[]>([]);
  const [recepty, setRecepty] = useState<Recepta[]>([]);
  const [kategorie, setKategorie] = useState<Kategoria[]>([]);
  const [platnosci, setPlatnosci] = useState<Platnosc[]>([]);

  const [dateRange, setDateRange] = useState<DateRangeKey>('all');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [
        zamowieniaData,
        produktyData,
        klienciData,
        receptyData,
        kategorieData,
        platnosciData,
      ] = await Promise.all([
        zamowieniaService.getAll(),
        produktyService.getAll(),
        klienciService.getAll(),
        receptyService.getAll(),
        kategorieService.getAll(),
        platnosciService.getAll(),
      ]);

      setZamowienia(zamowieniaData);
      setProdukty(produktyData);
      setKlienci(klienciData);
      setRecepty(receptyData);
      setKategorie(kategorieData);
      setPlatnosci(platnosciData);
    } catch (err) {
      console.error(err);
      setError('Nie udało się wygenerować raportu. Sprawdź połączenie z API.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const kategorieMap = useMemo(() => {
    const map: Record<number, Kategoria> = {};
    for (const k of kategorie) map[k.id_kategorii] = k;
    return map;
  }, [kategorie]);

  const klienciMap = useMemo(() => {
    const map: Record<number, Klient> = {};
    for (const k of klienci) map[k.id_klienta] = k;
    return map;
  }, [klienci]);

  const platnosciByOrderMap = useMemo(() => {
    const map = new Map<number, Platnosc>();
    for (const p of platnosci) {
      const existing = map.get(p.id_zamowienia);
      if (!existing || p.status_platnosci === 'OPLACONA') {
        map.set(p.id_zamowienia, p);
      }
    }
    return map;
  }, [platnosci]);

  const filteredOrders = useMemo(() => {
    if (dateRange === 'all') return zamowienia;

    const now = new Date();
    const startOfCurrentMonth = new Date(now.getFullYear(), now.getMonth(), 1);
    const cutoff7d = new Date(now.getTime() - 7 * 24 * 60 * 60 * 1000);
    const cutoff30d = new Date(now.getTime() - 30 * 24 * 60 * 60 * 1000);

    return zamowienia.filter((z) => {
      const orderDate = new Date(z.data_zamowienia);
      if (Number.isNaN(orderDate.getTime())) return false;
      if (dateRange === '7d') return orderDate >= cutoff7d;
      if (dateRange === '30d') return orderDate >= cutoff30d;
      if (dateRange === 'month') return orderDate >= startOfCurrentMonth;
      return true;
    });
  }, [zamowienia, dateRange]);

  const isPaidOrder = useCallback(
    (z: Zamowienie): boolean => {
      if (z.status_zamowienia === 'ANULOWANE') return false;
      const payment = platnosciByOrderMap.get(z.id_zamowienia);
      if (payment?.status_platnosci === 'OPLACONA') return true;
      return PAID_ORDER_STATUSES.includes(z.status_zamowienia);
    },
    [platnosciByOrderMap],
  );

  // Sekcja 1: KPI
  const kpi = useMemo(() => {
    const paidOrders = filteredOrders.filter(isPaidOrder);
    const totalRevenue = paidOrders.reduce(
      (sum, z) => sum + Number(z.suma_calkowita ?? 0),
      0,
    );
    const completedOrders = filteredOrders.filter(
      (z) => z.status_zamowienia === 'ZREALIZOWANE',
    ).length;
    const inProgressOrders = filteredOrders.filter((z) =>
      ['NOWE', 'OPLACONE', 'W_REALIZACJI', 'WYSLANE'].includes(
        z.status_zamowienia,
      ),
    ).length;

    const lowStockCount = produkty.filter(
      (p) => (p.stan_magazynowy ?? 0) < 10,
    ).length;
    const outOfStockCount = produkty.filter(
      (p) => (p.stan_magazynowy ?? 0) === 0,
    ).length;

    const pendingRecepty = recepty.filter(
      (r) => r.status_recepty === 'NOWA',
    ).length;

    return {
      totalRevenue,
      paidOrdersCount: paidOrders.length,
      totalOrders: filteredOrders.length,
      completedOrders,
      inProgressOrders,
      lowStockCount,
      outOfStockCount,
      pendingRecepty,
      totalRecepty: recepty.length,
    };
  }, [filteredOrders, isPaidOrder, produkty, recepty]);

  // Sekcja 2: Przychód i liczba zamówień wg statusu
  const ordersByStatus = useMemo(() => {
    const totalCount = filteredOrders.length;
    return ORDER_STATUS_OPTIONS.map(({ value: status }) => {
      const matching = filteredOrders.filter(
        (z) => z.status_zamowienia === status,
      );
      const count = matching.length;
      const sum = matching.reduce(
        (acc, z) => acc + Number(z.suma_calkowita ?? 0),
        0,
      );
      const share = totalCount > 0 ? (count / totalCount) * 100 : 0;
      return { status, count, sum, share };
    });
  }, [filteredOrders]);

  // Sekcja 3: Alert niskiego stanu magazynowego (< 10)
  const lowStockProducts = useMemo(() => {
    return produkty
      .filter((p) => (p.stan_magazynowy ?? 0) < 10)
      .sort((a, b) => (a.stan_magazynowy ?? 0) - (b.stan_magazynowy ?? 0));
  }, [produkty]);

  // Sekcja 4: Top klienci wg wartości zamówień (bezwzględnie bez ANULOWANE)
  const topClients = useMemo(() => {
    const totals = new Map<number, { count: number; total: number }>();
    for (const z of filteredOrders) {
      if (z.status_zamowienia === 'ANULOWANE') continue;
      const entry = totals.get(z.id_klienta) ?? { count: 0, total: 0 };
      entry.count += 1;
      entry.total += Number(z.suma_calkowita ?? 0);
      totals.set(z.id_klienta, entry);
    }

    return Array.from(totals.entries())
      .map(([idKlienta, stats]) => ({
        idKlienta,
        klient: klienciMap[idKlienta] ?? null,
        count: stats.count,
        total: stats.total,
      }))
      .sort((a, b) => b.total - a.total)
      .slice(0, 10);
  }, [filteredOrders, klienciMap]);

  // Sekcja 5: Recepty i płatności wg statusu (spójne z panelem zamówień)
  const receptyByStatus = useMemo(() => {
    const total = recepty.length;
    return RECEPTA_STATUSES.map((status) => {
      const count = recepty.filter((r) => r.status_recepty === status).length;
      const share = total > 0 ? (count / total) * 100 : 0;
      return { status, count, share };
    });
  }, [recepty]);

  const platnosciByStatus = useMemo(() => {
    const total = filteredOrders.length;
    return EFFECTIVE_PAYMENT_STATUS_OPTIONS.map(({ value: status }) => {
      const matching = filteredOrders.filter((z) => {
        const payment = platnosciByOrderMap.get(z.id_zamowienia);
        return (
          resolveEffectivePaymentStatus(
            z.status_zamowienia,
            payment?.status_platnosci,
          ) === status
        );
      });
      const count = matching.length;
      const sum = matching.reduce(
        (acc, z) => acc + Number(z.suma_calkowita ?? 0),
        0,
      );
      const share = total > 0 ? (count / total) * 100 : 0;
      return { status, count, sum, share };
    });
  }, [filteredOrders, platnosciByOrderMap]);

  const handleExportCsv = () => {
    const selectedLabel =
      DATE_RANGE_OPTIONS.find((opt) => opt.key === dateRange)?.label ??
      'Wszystkie';

    const lines: string[] = [
      ['Zakres raportu', selectedLabel].map(escapeCsvCell).join(';'),
      ['Łączny przychód (opłacone)', zl(kpi.totalRevenue)]
        .map(escapeCsvCell)
        .join(';'),
      ['Liczba zamówień', kpi.totalOrders].map(escapeCsvCell).join(';'),
      ['Zamówienia opłacone', kpi.paidOrdersCount].map(escapeCsvCell).join(';'),
      '',
      [
        'Nr zamówienia',
        'Data',
        'Klient',
        'Status realizacji',
        'Status płatności',
        'Kwota (PLN)',
      ]
        .map(escapeCsvCell)
        .join(';'),
    ];

    const sortedOrders = [...filteredOrders].sort(
      (a, b) =>
        new Date(b.data_zamowienia).getTime() -
        new Date(a.data_zamowienia).getTime(),
    );

    for (const z of sortedOrders) {
      const klient = klienciMap[z.id_klienta];
      const klientName = klient
        ? `${klient.imie} ${klient.nazwisko}`
        : `Klient #${z.id_klienta}`;
      const payment = platnosciByOrderMap.get(z.id_zamowienia);
      const effectivePayment = resolveEffectivePaymentStatus(
        z.status_zamowienia,
        payment?.status_platnosci,
      );

      lines.push(
        [
          z.id_zamowienia,
          formatDateCompactPl(z.data_zamowienia),
          klientName,
          ORDER_STATUS_LABELS[z.status_zamowienia] ?? z.status_zamowienia,
          EFFECTIVE_PAYMENT_STATUS_LABELS[effectivePayment] ?? effectivePayment,
          Number(z.suma_calkowita ?? 0)
            .toFixed(2)
            .replace('.', ','),
        ]
          .map(escapeCsvCell)
          .join(';'),
      );
    }

    const csvContent = '\uFEFF' + lines.join('\r\n');
    const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const today = new Date().toISOString().slice(0, 10);
    const link = document.createElement('a');
    link.href = url;
    link.download = `raport-apteka-${dateRange}-${today}.csv`;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  return (
    <div className="space-y-5">
      {/* Nagłówek z filtrem dat i eksportem CSV */}
      <div className="flex flex-col lg:flex-row gap-4 justify-between items-start lg:items-center">
        <h1 className="text-2xl font-bold text-foreground">Raporty</h1>

        <div className="flex flex-wrap items-center gap-3 w-full lg:w-auto lg:justify-end">
          <div
            role="group"
            aria-label="Zakres dat raportu"
            className="inline-flex flex-wrap items-center rounded-sm bg-muted p-1 gap-0.5"
          >
            {DATE_RANGE_OPTIONS.map((opt) => {
              const active = dateRange === opt.key;
              return (
                <button
                  key={opt.key}
                  type="button"
                  onClick={() => setDateRange(opt.key)}
                  className={`px-3 py-1.5 rounded-sm text-xs font-medium transition-colors whitespace-nowrap ${
                    active
                      ? 'bg-primary text-primary-foreground'
                      : 'text-muted-foreground hover:text-foreground'
                  }`}
                >
                  {opt.label}
                </button>
              );
            })}
          </div>

          <button
            type="button"
            onClick={handleExportCsv}
            disabled={loading}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-sm border border-foreground/80 bg-card hover:bg-muted disabled:opacity-50 text-foreground text-xs font-medium transition-colors whitespace-nowrap"
          >
            Eksportuj CSV
          </button>
        </div>
      </div>

      {error && (
        <div className="bg-destructive/10 border border-destructive/25 rounded-2xl p-4 text-sm text-destructive flex items-center justify-between gap-4">
          <span>{error}</span>
          <button
            type="button"
            onClick={load}
            className="px-3 py-1.5 rounded-xl bg-destructive hover:bg-destructive/90 text-destructive-foreground text-xs font-semibold"
          >
            Spróbuj ponownie
          </button>
        </div>
      )}

      {loading ? (
        <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-20 flex flex-col items-center justify-center gap-3">
          <div className="w-9 h-9 border-[3px] border-primary border-t-transparent rounded-full animate-spin" />
          <p className="text-sm font-medium text-muted-foreground">
            Generowanie zestawień raportowych...
          </p>
        </div>
      ) : (
        <>
          {/* Sekcja 1: Karty KPI */}
          <section className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
            <div className="bg-card rounded-sm border border-border p-5 space-y-1">
              <p className="text-xs font-medium text-muted-foreground">
                Łączny przychód
              </p>
              <p className="text-2xl font-mono font-semibold text-foreground tabular-nums">
                {zl(kpi.totalRevenue)}
              </p>
              <p className="text-xs text-muted-foreground">
                Opłacone zamówienia:{' '}
                <span className="font-mono tabular-nums">{kpi.paidOrdersCount}</span>
              </p>
            </div>

            <div className="bg-card rounded-sm border border-border p-5 space-y-1">
              <p className="text-xs font-medium text-muted-foreground">
                Liczba zamówień
              </p>
              <p className="text-2xl font-mono font-semibold text-card-foreground tabular-nums">
                {kpi.totalOrders}
              </p>
              <p className="text-xs text-muted-foreground">
                W toku:{' '}
                <span className="font-mono tabular-nums">{kpi.inProgressOrders}</span>{' '}
                • Zrealizowane:{' '}
                <span className="font-mono tabular-nums">{kpi.completedOrders}</span>
              </p>
            </div>

            <div className="bg-card rounded-sm border border-border p-5 space-y-1">
              <p className="text-xs font-medium text-muted-foreground">
                Produkty do uzupełnienia
              </p>
              <p
                className={`text-2xl font-mono font-semibold tabular-nums ${
                  kpi.lowStockCount === 0
                    ? STATUS_VARIANT_STYLES.success.text
                    : kpi.outOfStockCount > 0
                      ? STATUS_VARIANT_STYLES.destructive.text
                      : STATUS_VARIANT_STYLES.warning.text
                }`}
              >
                {kpi.lowStockCount}
              </p>
              <p className="text-xs text-muted-foreground">
                {kpi.lowStockCount === 0 ? (
                  'Wszystkie produkty dostępne'
                ) : (
                  <>
                    Stan &lt; 10 szt. (brak na stanie:{' '}
                    <span className="font-mono tabular-nums">
                      {kpi.outOfStockCount}
                    </span>
                    )
                  </>
                )}
              </p>
            </div>

            <div className="bg-card rounded-sm border border-border p-5 space-y-1">
              <p className="text-xs font-medium text-muted-foreground">
                Recepty do weryfikacji
              </p>
              <p
                className={`text-2xl font-mono font-semibold tabular-nums ${STATUS_VARIANT_STYLES.info.text}`}
              >
                {kpi.pendingRecepty}
              </p>
              <p className="text-xs text-muted-foreground">
                Oczekujące na weryfikację • łącznie:{' '}
                <span className="font-mono tabular-nums">{kpi.totalRecepty}</span>
              </p>
            </div>
          </section>

          {/* Sekcja 2: Przychód i liczba zamówień wg statusu (jedyna sekcja z paskiem postępu) */}
          <section className="bg-card rounded-sm border border-border overflow-hidden">
            <div className="px-6 py-4 border-b border-border/60 flex items-center justify-between">
              <h3 className="text-base font-semibold text-card-foreground">
                Przychód i liczba zamówień wg statusu
              </h3>
              <Link
                to="/panel/zamowienia"
                className="text-xs font-medium text-accent hover:underline"
              >
                Zamówienia →
              </Link>
            </div>

            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse">
                <thead>
                  <tr className="bg-muted border-b border-border text-xs font-medium text-muted-foreground">
                    <th className="py-3 px-6">Status</th>
                    <th className="py-3 px-6 text-right">Liczba zamówień</th>
                    <th className="py-3 px-6 text-right">Łączna wartość</th>
                    <th className="py-3 px-6 w-56">Udział procentowy</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border/60 text-sm">
                  {ordersByStatus.map((row) => (
                    <tr key={row.status} className="hover:bg-muted/50">
                      <td className="py-3.5 px-6 whitespace-nowrap">
                        <OrderStatusBadge status={row.status} />
                      </td>
                      <td className="py-3.5 px-6 text-right font-mono font-medium text-card-foreground tabular-nums">
                        {row.count}
                      </td>
                      <td className="py-3.5 px-6 text-right font-mono font-semibold text-card-foreground tabular-nums whitespace-nowrap">
                        {zl(row.sum)}
                      </td>
                      <td className="py-3.5 px-6">
                        <div className="flex items-center gap-3">
                          <div className="flex-1 h-1.5 bg-muted rounded-none overflow-hidden">
                            <div
                              className="h-full bg-primary"
                              style={{ width: `${row.share.toFixed(1)}%` }}
                            />
                          </div>
                          <span className="text-xs font-mono font-medium text-muted-foreground tabular-nums w-12 text-right">
                            {row.share.toFixed(1)}%
                          </span>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>

          {/* Sekcja 3: Alert niskiego stanu magazynowego — renderowany wyłącznie gdy są braki */}
          {lowStockProducts.length > 0 && (
            <section className="bg-card rounded-sm border border-border overflow-hidden">
              <div className="px-6 py-4 border-b border-border/60 flex items-center justify-between">
                <h3 className="text-base font-semibold text-card-foreground">
                  Alert niskiego stanu magazynowego (&lt; 10 szt.)
                </h3>
                <Link
                  to="/panel/produkty"
                  className="text-xs font-medium text-accent hover:underline"
                >
                  Produkty →
                </Link>
              </div>

              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse">
                  <thead>
                    <tr className="bg-muted border-b border-border text-xs font-medium text-muted-foreground">
                      <th className="py-3 px-6">ID</th>
                      <th className="py-3 px-6">Nazwa produktu</th>
                      <th className="py-3 px-6">Kategoria</th>
                      <th className="py-3 px-6">Stan</th>
                      <th className="py-3 px-6 text-right">Cena</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-border/60 text-sm">
                    {lowStockProducts.map((p) => {
                      const kat = kategorieMap[p.id_kategorii];
                      return (
                        <tr
                          key={p.id_produktu}
                          className="hover:bg-muted/50"
                        >
                          <td className="py-3.5 px-6 font-mono tabular-nums text-xs text-muted-foreground whitespace-nowrap">
                            #{p.id_produktu}
                          </td>
                          <td className="py-3.5 px-6 font-semibold text-card-foreground">
                            {p.nazwa_produktu}
                          </td>
                          <td className="py-3.5 px-6 text-muted-foreground">
                            {kat ? kat.nazwa_kategorii : `#${p.id_kategorii}`}
                          </td>
                          <td className="py-3.5 px-6 whitespace-nowrap">
                            <StockBadge
                              qty={p.stan_magazynowy ?? 0}
                              compact
                              className="font-mono tabular-nums"
                            />
                          </td>
                          <td className="py-3.5 px-6 text-right font-mono font-medium text-card-foreground tabular-nums whitespace-nowrap">
                            {zl(Number(p.cena))}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </section>
          )}

          {/* Sekcja 4 i 5: Top Klienci + Podsumowanie recept i płatności */}
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 items-start">
            {/* Sekcja 4: Top Klienci */}
            <section className="bg-card rounded-sm border border-border overflow-hidden">
              <div className="px-6 py-4 border-b border-border/60 flex items-center justify-between">
                <h3 className="text-base font-semibold text-card-foreground">
                  Top klienci wg wartości zamówień
                </h3>
                <Link
                  to="/panel/klienci"
                  className="text-xs font-medium text-accent hover:underline"
                >
                  Klienci →
                </Link>
              </div>

              {topClients.length === 0 ? (
                <div className="p-8 text-center text-sm text-muted-foreground">
                  Brak nieanulowanych zamówień w wybranym okresie.
                </div>
              ) : (
                <div className="overflow-x-auto">
                  <table className="w-full text-left border-collapse">
                    <thead>
                      <tr className="bg-muted border-b border-border text-xs font-medium text-muted-foreground">
                        <th className="py-3 px-5">Klient</th>
                        <th className="py-3 px-5 text-right">Zamówienia</th>
                        <th className="py-3 px-5 text-right">Łączna kwota</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-border/60 text-sm">
                      {topClients.map((row) => (
                        <tr
                          key={row.idKlienta}
                          className="hover:bg-muted/50"
                        >
                          <td className="py-3.5 px-5">
                            {row.klient ? (
                              <div>
                                <p className="font-semibold text-card-foreground">
                                  {row.klient.imie} {row.klient.nazwisko}
                                </p>
                                <p className="text-xs text-muted-foreground">
                                  {row.klient.email}
                                </p>
                              </div>
                            ) : (
                              <span className="font-mono tabular-nums text-xs text-muted-foreground">
                                Klient #{row.idKlienta}
                              </span>
                            )}
                          </td>
                          <td className="py-3.5 px-5 text-right font-mono font-medium text-foreground/80 tabular-nums">
                            {row.count}
                          </td>
                          <td className="py-3.5 px-5 text-right font-mono font-semibold text-foreground tabular-nums whitespace-nowrap">
                            {zl(row.total)}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </section>

            {/* Sekcja 5: Podsumowanie recept i płatności (bez zbędnych pasków postępu) */}
            <div className="space-y-6">
              <section className="bg-card rounded-sm border border-border overflow-hidden">
                <div className="px-6 py-4 border-b border-border/60 flex items-center justify-between">
                  <h3 className="text-base font-semibold text-card-foreground">
                    Podsumowanie recept wg statusu
                  </h3>
                  <Link
                    to="/panel/recepty"
                    className="text-xs font-medium text-accent hover:underline"
                  >
                    Recepty →
                  </Link>
                </div>

                <ul className="divide-y divide-border/60">
                  {receptyByStatus.map((row) => (
                    <li
                      key={row.status}
                      className="px-6 py-3 flex items-center justify-between gap-4 text-sm"
                    >
                      <ReceptaStatusBadge status={row.status} />
                      <div className="flex items-center gap-3 font-mono tabular-nums">
                        <span className="font-semibold text-card-foreground">
                          {row.count}
                        </span>
                        <span className="text-xs text-muted-foreground w-12 text-right">
                          {row.share.toFixed(0)}%
                        </span>
                      </div>
                    </li>
                  ))}
                </ul>
              </section>

              <section className="bg-card rounded-sm border border-border overflow-hidden">
                <div className="px-6 py-4 border-b border-border/60">
                  <h3 className="text-base font-semibold text-card-foreground">
                    Podsumowanie płatności wg statusu
                  </h3>
                </div>

                <ul className="divide-y divide-border/60">
                  {platnosciByStatus.map((row) => (
                    <li
                      key={row.status}
                      className="px-6 py-3 flex items-center justify-between gap-4 text-sm"
                    >
                      <PlatnoscStatusBadge status={row.status} />
                      <div className="flex items-center gap-4 font-mono tabular-nums">
                        <span className="text-xs text-muted-foreground">
                          {row.count} ({row.share.toFixed(0)}%)
                        </span>
                        <span className="font-semibold text-card-foreground w-24 text-right whitespace-nowrap">
                          {zl(row.sum)}
                        </span>
                      </div>
                    </li>
                  ))}
                </ul>
              </section>
            </div>
          </div>
        </>
      )}
    </div>
  );
};
