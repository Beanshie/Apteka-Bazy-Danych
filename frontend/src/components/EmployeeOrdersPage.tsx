import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { zamowieniaService } from '../services/zamowieniaService';
import { platnosciService } from '../services/platnosciService';
import { klienciService } from '../services/klienciService';
import { produktyService } from '../services/produktyService';
import type { Zamowienie } from '../types/zamowienie';
import type { Platnosc } from '../types/platnosc';
import type { Klient } from '../types/klient';
import type { Produkt } from '../types/produkt';
import {
  EFFECTIVE_PAYMENT_STATUS_OPTIONS,
  ORDER_STATUS_OPTIONS,
  OrderStatusBadge,
  PlatnoscStatusBadge,
  resolveEffectivePaymentStatus,
} from './Badges';
import { formatDateCompactPl, zl } from '../utils/format';

export const EmployeeOrdersPage: React.FC = () => {
  const navigate = useNavigate();
  const [zamowienia, setZamowienia] = useState<Zamowienie[]>([]);
  const [platnosciMap, setPlatnosciMap] = useState<Record<number, Platnosc>>({});
  const [klienciMap, setKlienciMap] = useState<Record<number, Klient>>({});
  const [rxOrderMap, setRxOrderMap] = useState<Record<number, boolean>>({});

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [statusFilter, setStatusFilter] = useState<string>('');
  const [paymentFilter, setPaymentFilter] = useState<string>('');
  const [query, setQuery] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [ordersData, paymentsData, clientsData, productsData] =
        await Promise.all([
          zamowieniaService.getAll(),
          platnosciService.getAll().catch(() => [] as Platnosc[]),
          klienciService.getAll().catch(() => [] as Klient[]),
          produktyService.getAll().catch(() => [] as Produkt[]),
        ]);

      setZamowienia(ordersData);

      const pMap: Record<number, Platnosc> = {};
      for (const p of paymentsData) {
        const existing = pMap[p.id_zamowienia];
        if (!existing || p.status_platnosci === 'OPLACONA') {
          pMap[p.id_zamowienia] = p;
        }
      }
      setPlatnosciMap(pMap);

      const kMap: Record<number, Klient> = {};
      for (const k of clientsData) {
        kMap[k.id_klienta] = k;
      }
      setKlienciMap(kMap);

      const rxProductIds = new Set(
        productsData.filter((p) => p.wymaga_recepty).map((p) => p.id_produktu),
      );

      const rxEntries = await Promise.all(
        ordersData.map(async (order) => {
          try {
            const pozycje = await zamowieniaService.getPozycje(
              order.id_zamowienia,
            );
            const hasRx = pozycje.some(
              (poz) =>
                poz.id_recepty != null || rxProductIds.has(poz.id_produktu),
            );
            return [order.id_zamowienia, hasRx] as const;
          } catch {
            return [order.id_zamowienia, false] as const;
          }
        }),
      );

      const rMap: Record<number, boolean> = {};
      for (const [orderId, hasRx] of rxEntries) {
        rMap[orderId] = hasRx;
      }
      setRxOrderMap(rMap);
    } catch (err) {
      console.error(err);
      setError('Nie udało się pobrać listy zamówień.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return [...zamowienia]
      .sort((a, b) => {
        const timeDiff =
          new Date(b.data_zamowienia).getTime() -
          new Date(a.data_zamowienia).getTime();
        if (!Number.isNaN(timeDiff) && timeDiff !== 0) return timeDiff;
        return b.id_zamowienia - a.id_zamowienia;
      })
      .filter((z) => {
        if (statusFilter && z.status_zamowienia !== statusFilter) return false;
        if (paymentFilter) {
          const effectivePayment = resolveEffectivePaymentStatus(
            z.status_zamowienia,
            platnosciMap[z.id_zamowienia]?.status_platnosci,
          );
          if (effectivePayment !== paymentFilter) return false;
        }
        if (q) {
          const klient = klienciMap[z.id_klienta];
          const klientText = klient
            ? `${klient.imie} ${klient.nazwisko} ${klient.email}`.toLowerCase()
            : '';
          const match =
            String(z.id_zamowienia).includes(q.replace(/^#/, '')) ||
            klientText.includes(q);
          if (!match) return false;
        }
        return true;
      });
  }, [zamowienia, klienciMap, platnosciMap, statusFilter, paymentFilter, query]);

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-slate-900">Zamówienia</h1>
      </div>

      <div className="bg-white rounded-2xl p-4 shadow-sm border border-slate-200/80">
        <div className="flex flex-wrap items-center gap-3">
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Szukaj numer zamówienia lub klienta"
            className="flex-1 min-w-[240px] px-3.5 py-2 bg-slate-50 border border-slate-200 rounded-xl text-sm focus:outline-none focus:ring-2 focus:ring-teal-500/20 focus:border-teal-500"
          />

          <select
            aria-label="Filtruj status realizacji"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            className="px-3 py-2 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-700 focus:outline-none focus:ring-2 focus:ring-teal-500/20 focus:border-teal-500"
          >
            <option value="">Status realizacji: Wszystkie</option>
            {ORDER_STATUS_OPTIONS.map((s) => (
              <option key={s.value} value={s.value}>
                {s.label}
              </option>
            ))}
          </select>

          <select
            aria-label="Filtruj status płatności"
            value={paymentFilter}
            onChange={(e) => setPaymentFilter(e.target.value)}
            className="px-3 py-2 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-700 focus:outline-none focus:ring-2 focus:ring-teal-500/20 focus:border-teal-500"
          >
            <option value="">Status płatności: Wszystkie</option>
            {EFFECTIVE_PAYMENT_STATUS_OPTIONS.map((s) => (
              <option key={s.value} value={s.value}>
                {s.label}
              </option>
            ))}
          </select>

          {(query || statusFilter || paymentFilter) && (
            <button
              type="button"
              onClick={() => {
                setQuery('');
                setStatusFilter('');
                setPaymentFilter('');
              }}
              className="px-3 py-2 text-xs font-semibold text-slate-600 hover:text-rose-600 rounded-xl border border-slate-200 hover:bg-slate-50"
            >
              Wyczyść filtry
            </button>
          )}
        </div>
      </div>

      {error && (
        <div className="bg-rose-50 border border-rose-200 rounded-2xl p-4 text-sm text-rose-800 flex items-center justify-between gap-4">
          <span>{error}</span>
          <button
            type="button"
            onClick={() => setError(null)}
            className="text-xs font-semibold text-rose-700 hover:underline whitespace-nowrap"
          >
            Zamknij
          </button>
        </div>
      )}

      <div className="bg-white rounded-2xl shadow-sm border border-slate-200/80 overflow-hidden">
        <div className="overflow-x-auto relative min-h-[260px]">
          {loading && (
            <div className="absolute inset-0 bg-white/80 backdrop-blur-sm z-20 flex flex-col items-center justify-center gap-3">
              <div className="w-9 h-9 border-[3px] border-teal-600 border-t-transparent rounded-full animate-spin" />
              <p className="text-sm font-medium text-slate-600">
                Ładowanie zamówień...
              </p>
            </div>
          )}

          {!loading && filtered.length === 0 ? (
            <div className="py-16 text-center text-sm text-slate-500">
              Brak zamówień spełniających kryteria wyszukiwania.
            </div>
          ) : (
            <table className="w-full text-left border-collapse">
              <thead>
                <tr className="bg-slate-50/80 border-b border-slate-200 text-xs font-semibold uppercase tracking-wider text-slate-500">
                  <th className="py-3.5 px-4 whitespace-nowrap">Nr zamówienia</th>
                  <th className="py-3.5 px-4 whitespace-nowrap">Klient</th>
                  <th className="py-3.5 px-4 whitespace-nowrap">Data</th>
                  <th className="py-3.5 px-4 whitespace-nowrap">Kwota</th>
                  <th className="py-3.5 px-4 whitespace-nowrap">
                    Status realizacji
                  </th>
                  <th className="py-3.5 px-4 whitespace-nowrap">
                    Status płatności
                  </th>
                  <th className="py-3.5 px-4 text-right whitespace-nowrap">
                    Szczegóły
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 text-sm">
                {filtered.map((zamowienie) => {
                  const klient = klienciMap[zamowienie.id_klienta];
                  const platnosc = platnosciMap[zamowienie.id_zamowienia];
                  const hasRx = Boolean(rxOrderMap[zamowienie.id_zamowienia]);
                  const effectivePaymentStatus = resolveEffectivePaymentStatus(
                    zamowienie.status_zamowienia,
                    platnosc?.status_platnosci,
                  );

                  return (
                    <tr
                      key={zamowienie.id_zamowienia}
                      onClick={() =>
                        navigate(`/zamowienia/${zamowienie.id_zamowienia}`)
                      }
                      className="hover:bg-slate-50/80 transition-colors cursor-pointer"
                    >
                      <td className="py-3.5 px-4 font-mono font-semibold text-slate-900 whitespace-nowrap">
                        <div className="inline-flex items-center gap-2">
                          <span>{zamowienie.id_zamowienia}</span>
                          {hasRx && (
                            <span
                              title="Zamówienie zawiera leki na receptę"
                              className="inline-flex items-center px-1.5 py-0.5 rounded font-sans text-[11px] font-semibold bg-purple-100 text-purple-700 border border-purple-200 leading-none"
                            >
                              Rx
                            </span>
                          )}
                        </div>
                      </td>
                      <td
                        className="py-3.5 px-4 whitespace-nowrap"
                        title={klient?.email}
                      >
                        {klient ? (
                          <span className="font-medium text-slate-900">
                            {klient.imie} {klient.nazwisko}
                          </span>
                        ) : (
                          <span className="font-mono text-xs text-slate-500">
                            Klient #{zamowienie.id_klienta}
                          </span>
                        )}
                      </td>
                      <td className="py-3.5 px-4 text-xs text-slate-600 whitespace-nowrap">
                        {formatDateCompactPl(zamowienie.data_zamowienia)}
                      </td>
                      <td className="py-3.5 px-4 font-semibold text-slate-900 whitespace-nowrap">
                        {zl(zamowienie.suma_calkowita)}
                      </td>
                      <td className="py-3.5 px-4 whitespace-nowrap">
                        <OrderStatusBadge status={zamowienie.status_zamowienia} />
                      </td>
                      <td className="py-3.5 px-4 whitespace-nowrap">
                        <PlatnoscStatusBadge status={effectivePaymentStatus} />
                      </td>
                      <td
                        className="py-3.5 px-4 text-right whitespace-nowrap"
                        onClick={(e) => e.stopPropagation()}
                      >
                        <Link
                          to={`/zamowienia/${zamowienie.id_zamowienia}`}
                          className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-200 text-xs font-semibold text-teal-700 hover:bg-teal-50 hover:border-teal-200 transition-all"
                        >
                          Szczegóły →
                        </Link>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )}
        </div>

        <div className="bg-slate-50/50 px-4 py-3 border-t border-slate-200/80 flex items-center justify-between text-xs text-slate-500">
          <span>
            Wyświetlono {filtered.length} z {zamowienia.length} zamówień
          </span>
        </div>
      </div>
    </div>
  );
};
