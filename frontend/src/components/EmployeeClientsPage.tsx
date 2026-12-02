import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { klienciService } from '../services/klienciService';
import { adresyService } from '../services/adresyService';
import { receptyService } from '../services/receptyService';
import { zamowieniaService } from '../services/zamowieniaService';
import type { Klient } from '../types/klient';
import type { AdresKlienta } from '../types/adres_klienta';
import type { Recepta } from '../types/recepta';
import type { Zamowienie } from '../types/zamowienie';
import { OrderStatusBadge, ReceptaStatusBadge } from './Badges';
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet';
import { formatDateShortPl, formatPhonePl, zl } from '../utils/format';

const formatOrderCount = (count: number): string => {
  if (count === 0) return 'Brak';
  if (count === 1) return '1 zamówienie';
  const mod10 = count % 10;
  const mod100 = count % 100;
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
    return `${count} zamówienia`;
  }
  return `${count} zamówień`;
};

export const EmployeeClientsPage: React.FC = () => {
  const [klienci, setKlienci] = useState<Klient[]>([]);
  const [ordersCountMap, setOrdersCountMap] = useState<Record<number, number>>(
    {},
  );
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [query, setQuery] = useState('');

  // Szuflada szczegółów wybranego klienta
  const [selectedKlient, setSelectedKlient] = useState<Klient | null>(null);
  const [loadingDetails, setLoadingDetails] = useState(false);
  const [adresy, setAdresy] = useState<AdresKlienta[]>([]);
  const [recepty, setRecepty] = useState<Recepta[]>([]);
  const [zamowienia, setZamowienia] = useState<Zamowienie[]>([]);
  const [ordersError, setOrdersError] = useState<string | null>(null);
  const [addressesError, setAddressesError] = useState<string | null>(null);
  const [prescriptionsError, setPrescriptionsError] = useState<string | null>(
    null,
  );

  const requestIdRef = useRef(0);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [clientsData, allOrdersData] = await Promise.all([
        klienciService.getAll(),
        zamowieniaService.getAll().catch(() => [] as Zamowienie[]),
      ]);
      setKlienci(clientsData);

      const counts: Record<number, number> = {};
      for (const order of allOrdersData) {
        counts[order.id_klienta] = (counts[order.id_klienta] ?? 0) + 1;
      }
      setOrdersCountMap(counts);
    } catch (err) {
      console.error(err);
      setError('Nie udało się pobrać listy klientów.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const openClientSheet = async (klient: Klient) => {
    const reqId = ++requestIdRef.current;
    setSelectedKlient(klient);
    setLoadingDetails(true);
    setOrdersError(null);
    setAddressesError(null);
    setPrescriptionsError(null);
    setZamowienia([]);
    setAdresy([]);
    setRecepty([]);

    const [ordersRes, addressesRes, prescriptionsRes] =
      await Promise.allSettled([
        zamowieniaService.getByKlientId(klient.id_klienta),
        adresyService.getAll({ id_klienta: klient.id_klienta }),
        receptyService.getAll({ id_klienta: klient.id_klienta }),
      ]);

    if (requestIdRef.current !== reqId) return;

    if (ordersRes.status === 'fulfilled') {
      const sortedOrders = [...ordersRes.value].sort((a, b) => {
        const diff =
          new Date(b.data_zamowienia).getTime() -
          new Date(a.data_zamowienia).getTime();
        if (!Number.isNaN(diff) && diff !== 0) return diff;
        return b.id_zamowienia - a.id_zamowienia;
      });
      setZamowienia(sortedOrders);
    } else {
      console.warn('Nie udało się pobrać zamówień klienta:', ordersRes.reason);
      setOrdersError('Nie udało się pobrać zamówień klienta.');
    }

    if (addressesRes.status === 'fulfilled') {
      setAdresy(addressesRes.value);
    } else {
      console.warn('Nie udało się pobrać adresów klienta:', addressesRes.reason);
      setAddressesError('Nie udało się pobrać zapisanych adresów.');
    }

    if (prescriptionsRes.status === 'fulfilled') {
      setRecepty(prescriptionsRes.value);
    } else {
      console.warn(
        'Nie udało się pobrać e-recept klienta:',
        prescriptionsRes.reason,
      );
      setPrescriptionsError('Nie udało się pobrać listy e-recept.');
    }

    setLoadingDetails(false);
  };

  const closeClientSheet = () => {
    requestIdRef.current += 1;
    setSelectedKlient(null);
  };

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return klienci;
    const idQuery = q.replace(/^#/, '');
    return klienci.filter(
      (k) =>
        `${k.imie} ${k.nazwisko}`.toLowerCase().includes(q) ||
        k.email.toLowerCase().includes(q) ||
        (k.telefon ?? '').toLowerCase().includes(q) ||
        String(k.id_klienta) === idQuery,
    );
  }, [klienci, query]);

  return (
    <div className="space-y-6">
      {/* Szuflada z profilem wybranego klienta */}
      <Sheet
        open={selectedKlient !== null}
        onOpenChange={(open) => {
          if (!open) closeClientSheet();
        }}
      >
        <SheetContent
          side="right"
          className="data-[side=right]:w-full data-[side=right]:sm:max-w-xl overflow-y-auto p-0 gap-0"
        >
          {selectedKlient && (
            <>
              <SheetHeader className="px-5 py-4 pr-12 border-b border-slate-200 bg-slate-50/70">
                <SheetTitle className="text-base font-bold text-slate-900">
                  {selectedKlient.imie} {selectedKlient.nazwisko}
                </SheetTitle>
                <SheetDescription className="text-xs text-slate-600 flex flex-wrap items-center gap-x-3 gap-y-0.5">
                  <span>{selectedKlient.email}</span>
                  {selectedKlient.telefon && (
                    <span className="tabular-nums">
                      tel. {formatPhonePl(selectedKlient.telefon)}
                    </span>
                  )}
                </SheetDescription>
              </SheetHeader>

              <div className="p-5 space-y-5">
                {loadingDetails ? (
                  <div className="py-12 flex flex-col items-center justify-center gap-2.5">
                    <div className="w-6 h-6 border-2 border-teal-600 border-t-transparent rounded-full animate-spin" />
                    <span className="text-xs text-slate-600">
                      Pobieranie danych klienta...
                    </span>
                  </div>
                ) : (
                  <>
                    {/* Sekcja: Zamówienia */}
                    <section className="space-y-2.5">
                      <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                        Zamówienia ({zamowienia.length})
                      </h3>
                      {ordersError ? (
                        <div className="p-3 rounded-lg bg-rose-50 border border-rose-200 text-xs text-rose-800">
                          {ordersError}
                        </div>
                      ) : zamowienia.length === 0 ? (
                        <p className="text-xs text-slate-400">Brak zamówień</p>
                      ) : (
                        <ul className="space-y-2">
                          {zamowienia.map((z) => (
                            <li
                              key={z.id_zamowienia}
                              className="p-3 rounded-lg bg-slate-50/70 border border-slate-200 text-xs space-y-1.5"
                            >
                              <div className="flex items-center justify-between gap-2">
                                <Link
                                  to={`/zamowienia/${z.id_zamowienia}`}
                                  onClick={closeClientSheet}
                                  className="font-sans font-medium text-teal-700 hover:underline"
                                >
                                  Zamówienie {z.id_zamowienia} →
                                </Link>
                                <span className="font-semibold text-slate-900 tabular-nums whitespace-nowrap">
                                  {zl(Number(z.suma_calkowita))}
                                </span>
                              </div>
                              <div className="flex items-center justify-between gap-2">
                                <span className="text-slate-500 tabular-nums">
                                  {formatDateShortPl(z.data_zamowienia)}
                                </span>
                                <OrderStatusBadge status={z.status_zamowienia} />
                              </div>
                            </li>
                          ))}
                        </ul>
                      )}
                    </section>

                    {/* Sekcja: Zapisane adresy */}
                    <section className="space-y-2.5 pt-4 border-t border-slate-100">
                      <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                        Zapisane adresy ({adresy.length})
                      </h3>
                      {addressesError ? (
                        <div className="p-3 rounded-lg bg-rose-50 border border-rose-200 text-xs text-rose-800">
                          {addressesError}
                        </div>
                      ) : adresy.length === 0 ? (
                        <p className="text-xs text-slate-400">
                          Brak zapisanych adresów
                        </p>
                      ) : (
                        <ul className="space-y-2">
                          {adresy.map((a) => (
                            <li
                              key={a.id_adresu}
                              className="p-3 rounded-lg bg-slate-50/70 border border-slate-200 text-xs space-y-0.5"
                            >
                              <p className="font-medium text-slate-900">
                                ul. {a.ulica} {a.numer_domu}
                                {a.numer_mieszkania
                                  ? `/${a.numer_mieszkania}`
                                  : ''}
                              </p>
                              <p className="text-slate-500 tabular-nums">
                                {a.kod_pocztowy} {a.miasto}
                              </p>
                            </li>
                          ))}
                        </ul>
                      )}
                    </section>

                    {/* Sekcja: E-recepty */}
                    <section className="space-y-2.5 pt-4 border-t border-slate-100">
                      <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                        E-recepty ({recepty.length})
                      </h3>
                      {prescriptionsError ? (
                        <div className="p-3 rounded-lg bg-rose-50 border border-rose-200 text-xs text-rose-800">
                          {prescriptionsError}
                        </div>
                      ) : recepty.length === 0 ? (
                        <p className="text-xs text-slate-400">Brak recept</p>
                      ) : (
                        <ul className="space-y-2">
                          {recepty.map((r) => (
                            <li
                              key={r.id_recepty}
                              className="p-3 rounded-lg bg-slate-50/70 border border-slate-200 text-xs flex items-center justify-between gap-3"
                            >
                              <div className="space-y-0.5">
                                <p className="text-slate-600">
                                  Kod:{' '}
                                  <span className="font-mono font-semibold text-slate-900">
                                    {r.kod_recepty}
                                  </span>
                                </p>
                                <p className="text-slate-500 tabular-nums">
                                  PESEL: {r.pesel_pacjenta}
                                </p>
                              </div>
                              <ReceptaStatusBadge status={r.status_recepty} />
                            </li>
                          ))}
                        </ul>
                      )}
                    </section>
                  </>
                )}
              </div>
            </>
          )}
        </SheetContent>
      </Sheet>

      {/* Nagłówek na szarym tle */}
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-slate-900">Klienci</h1>
      </div>

      {/* Wyszukiwarka */}
      <div className="bg-white rounded-2xl p-4 shadow-sm border border-slate-200/80">
        <div className="flex flex-wrap items-center gap-3">
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Szukaj po imieniu, nazwisku, e-mailu lub ID..."
            className="flex-1 min-w-[240px] px-3.5 py-2 bg-slate-50 border border-slate-200 rounded-xl text-sm focus:outline-none focus:ring-2 focus:ring-teal-500/20 focus:border-teal-500"
          />
          {query && (
            <button
              type="button"
              onClick={() => setQuery('')}
              className="px-3 py-2 text-xs font-semibold text-slate-600 hover:text-rose-600 rounded-xl border border-slate-200 hover:bg-slate-50"
            >
              Wyczyść
            </button>
          )}
        </div>
      </div>

      {error && (
        <div className="bg-rose-50 border border-rose-200 rounded-2xl p-4 text-sm text-rose-800">
          {error}
        </div>
      )}

      {/* Tabela klientów */}
      <div className="bg-white rounded-2xl shadow-sm border border-slate-200/80 overflow-hidden">
        <div className="overflow-x-auto relative min-h-[220px]">
          {loading && (
            <div className="absolute inset-0 bg-white/80 backdrop-blur-sm z-20 flex flex-col items-center justify-center gap-3">
              <div className="w-9 h-9 border-[3px] border-teal-600 border-t-transparent rounded-full animate-spin" />
              <p className="text-sm font-medium text-slate-600">
                Ładowanie klientów...
              </p>
            </div>
          )}

          {!loading && filtered.length === 0 ? (
            <div className="py-16 text-center text-sm text-slate-500">
              Brak klientów spełniających kryteria wyszukiwania.
            </div>
          ) : (
            <table className="w-full text-left border-collapse">
              <thead>
                <tr className="bg-slate-50/80 border-b border-slate-200 text-xs font-semibold uppercase tracking-wider text-slate-500">
                  <th className="py-3.5 px-4 whitespace-nowrap">ID</th>
                  <th className="py-3.5 px-4 whitespace-nowrap">
                    Imię i nazwisko
                  </th>
                  <th className="py-3.5 px-4 whitespace-nowrap">E-mail</th>
                  <th className="py-3.5 px-4 whitespace-nowrap">Telefon</th>
                  <th className="py-3.5 px-4 whitespace-nowrap">
                    Liczba zamówień
                  </th>
                  <th className="py-3.5 px-4 text-right whitespace-nowrap">
                    Akcje
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 text-sm">
                {filtered.map((klient) => {
                  const ordersCount = ordersCountMap[klient.id_klienta] ?? 0;
                  return (
                    <tr
                      key={klient.id_klienta}
                      onClick={() => openClientSheet(klient)}
                      className="hover:bg-slate-50/80 transition-colors cursor-pointer"
                    >
                      <td className="py-3.5 px-4 font-mono text-xs text-slate-500 whitespace-nowrap">
                        #{klient.id_klienta}
                      </td>
                      <td className="py-3.5 px-4 font-semibold text-slate-900 whitespace-nowrap">
                        {klient.imie} {klient.nazwisko}
                      </td>
                      <td className="py-3.5 px-4 text-slate-600 whitespace-nowrap">
                        {klient.email}
                      </td>
                      <td className="py-3.5 px-4 text-slate-600 tabular-nums whitespace-nowrap">
                        {klient.telefon ? (
                          formatPhonePl(klient.telefon)
                        ) : (
                          <span className="text-slate-400">—</span>
                        )}
                      </td>
                      <td className="py-3.5 px-4 whitespace-nowrap">
                        {ordersCount > 0 ? (
                          <span className="font-medium text-slate-800">
                            {formatOrderCount(ordersCount)}
                          </span>
                        ) : (
                          <span className="text-slate-400">Brak</span>
                        )}
                      </td>
                      <td
                        className="py-3.5 px-4 text-right whitespace-nowrap"
                        onClick={(e) => e.stopPropagation()}
                      >
                        <button
                          type="button"
                          onClick={() => openClientSheet(klient)}
                          className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-200 text-xs font-semibold text-teal-700 hover:bg-teal-50 hover:border-teal-200 transition-all"
                        >
                          Szczegóły →
                        </button>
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
            Wyświetlono {filtered.length} z {klienci.length} klientów
          </span>
        </div>
      </div>
    </div>
  );
};
