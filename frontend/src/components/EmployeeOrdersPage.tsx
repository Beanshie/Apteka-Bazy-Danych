import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { zamowieniaService } from '../services/zamowieniaService';
import { platnosciService } from '../services/platnosciService';
import { klienciService } from '../services/klienciService';
import type { StatusZamowienia, Zamowienie } from '../types/zamowienie';
import type { Platnosc } from '../types/platnosc';
import type { Klient } from '../types/klient';
import { OrderStatusBadge, PlatnoscStatusBadge } from './Badges';
import { formatDateCompactPl, zl } from '../utils/format';

const ORDER_STATUSES: { value: StatusZamowienia; label: string }[] = [
  { value: 'NOWE', label: 'Przyjęte' },
  { value: 'OPLACONE', label: 'Opłacone' },
  { value: 'W_REALIZACJI', label: 'W realizacji' },
  { value: 'WYSLANE', label: 'W dostawie' },
  { value: 'ZREALIZOWANE', label: 'Zrealizowane' },
  { value: 'ANULOWANE', label: 'Anulowane' },
];

export const EmployeeOrdersPage: React.FC = () => {
  const navigate = useNavigate();
  const [zamowienia, setZamowienia] = useState<Zamowienie[]>([]);
  const [platnosciMap, setPlatnosciMap] = useState<Record<number, Platnosc>>({});
  const [klienciMap, setKlienciMap] = useState<Record<number, Klient>>({});

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [statusFilter, setStatusFilter] = useState<string>('');
  const [query, setQuery] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [ordersData, paymentsData, clientsData] = await Promise.all([
        zamowieniaService.getAll(),
        platnosciService.getAll().catch(() => [] as Platnosc[]),
        klienciService.getAll().catch(() => [] as Klient[]),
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
          new Date(b.data_zamowienia).getTime() - new Date(a.data_zamowienia).getTime();
        if (!Number.isNaN(timeDiff) && timeDiff !== 0) return timeDiff;
        return b.id_zamowienia - a.id_zamowienia;
      })
      .filter((z) => {
        if (statusFilter && z.status_zamowienia !== statusFilter) return false;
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
  }, [zamowienia, klienciMap, statusFilter, query]);

  return (
    <div className="space-y-6">
      <div className="bg-white rounded-2xl p-4 sm:p-6 shadow-sm border border-slate-200/80 space-y-4">
        <div className="flex flex-col sm:flex-row gap-4 justify-between items-start sm:items-center">
          <div>
            <h2 className="text-xl font-bold text-slate-900">Panel zamówień</h2>
            <p className="text-xs text-slate-500 mt-0.5">
              Podgląd zamówień apteki — wybierz zamówienie, aby zarządzać realizacją i płatnością
            </p>
          </div>

          <button
            type="button"
            onClick={load}
            disabled={loading}
            className="inline-flex items-center gap-2 px-4 py-2 bg-teal-600 hover:bg-teal-700 disabled:opacity-60 text-white font-medium text-sm rounded-xl transition-all"
          >
            Odśwież
          </button>
        </div>

        <div className="flex flex-wrap items-center gap-3 pt-3 border-t border-slate-100">
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Szukaj po numerze zamówienia lub kliencie (imię, nazwisko, e-mail)..."
            className="flex-1 min-w-[240px] px-3.5 py-2 bg-slate-50 border border-slate-200 rounded-xl text-sm focus:outline-none focus:ring-2 focus:ring-teal-500/20 focus:border-teal-500"
          />

          <select
            aria-label="Filtruj status zamówienia"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            className="px-3 py-2 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-700 focus:outline-none focus:ring-2 focus:ring-teal-500/20 focus:border-teal-500"
          >
            <option value="">Wszystkie statusy</option>
            {ORDER_STATUSES.map((s) => (
              <option key={s.value} value={s.value}>
                {s.label}
              </option>
            ))}
          </select>

          {(query || statusFilter) && (
            <button
              type="button"
              onClick={() => {
                setQuery('');
                setStatusFilter('');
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
              <p className="text-sm font-medium text-slate-600">Ładowanie zamówień...</p>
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
                  <th className="py-3.5 px-4 whitespace-nowrap">Status realizacji</th>
                  <th className="py-3.5 px-4 whitespace-nowrap">Status płatności</th>
                  <th className="py-3.5 px-4 text-right whitespace-nowrap">Szczegóły</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 text-sm">
                {filtered.map((zamowienie) => {
                  const klient = klienciMap[zamowienie.id_klienta];
                  const platnosc = platnosciMap[zamowienie.id_zamowienia];

                  return (
                    <tr
                      key={zamowienie.id_zamowienia}
                      onClick={() => navigate(`/zamowienia/${zamowienie.id_zamowienia}`)}
                      className="hover:bg-slate-50/80 transition-colors cursor-pointer"
                    >
                      <td className="py-3.5 px-4 font-mono font-semibold text-slate-900 whitespace-nowrap">
                        {zamowienie.id_zamowienia}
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
                        <OrderStatusBadge status={zamowienie.status_zamowienia} compact />
                      </td>
                      <td className="py-3.5 px-4 whitespace-nowrap">
                        {platnosc ? (
                          <PlatnoscStatusBadge status={platnosc.status_platnosci} compact />
                        ) : zamowienie.status_zamowienia === 'ANULOWANE' ? (
                          <span className="text-xs text-slate-400">Brak</span>
                        ) : (
                          <PlatnoscStatusBadge status="OCZEKUJACA" compact />
                        )}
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
