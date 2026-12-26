import React, { useCallback, useEffect, useState } from 'react';
import { Activity, CreditCard, Layers, Lock, Network, Radio, ShoppingCart, Users } from 'lucide-react';
import { extractErrorMessage, nexusApi, setAuthToken, setUnauthorizedHandler } from './api/nexusApi';
import type {
  AuthTokenView,
  BillingSummaryView,
  CommonCodeDto,
  CqrsStatusView,
  DeadLetterEventView,
  OfferingSpec,
  OrderDetailView,
  OutboxEventView,
  PageResult,
  PartnerPolicy,
  PartnerSettlementRow,
  PartySnapshot,
  ProductSpec,
  ResourcePoolView,
  ServiceHealthView,
  TaskView,
  TicketView,
} from './types/nexus';
import { DashboardPage } from './pages/DashboardPage';
import { CatalogOfferingPage } from './pages/CatalogOfferingPage';
import { OrderWorkbenchPage } from './pages/OrderWorkbenchPage';
import { FulfillmentMonitorPage } from './pages/FulfillmentMonitorPage';
import { BillingPartnerPage } from './pages/BillingPartnerPage';
import { CrmPartyPage } from './pages/CrmPartyPage';
import { MessagingMonitorPage } from './pages/MessagingMonitorPage';

type TabKey = 'dashboard' | 'catalog' | 'orders' | 'fulfillment' | 'billing' | 'crm' | 'messaging';
type ServiceKey = 'party-crm' | 'catalog' | 'order' | 'billing';

const settledItems = <T,>(result: PromiseSettledResult<PageResult<T>>): T[] =>
  result.status === 'fulfilled' ? result.value.items : [];

const settledValue = <T,>(result: PromiseSettledResult<T>, fallback: T): T =>
  result.status === 'fulfilled' ? result.value : fallback;

const ROLE_PRESETS = [
  { username: 'admin1', label: 'ADMIN (전체권한)' },
  { username: 'agent1', label: 'AGENT (청약·CRM)' },
  { username: 'engineer1', label: 'ENGINEER (현장개통)' },
  { username: 'billing1', label: 'BILLING_ADMIN (정산)' },
];

export const App: React.FC = () => {
  const [activeTab, setActiveTab] = useState<TabKey>('dashboard');
  const [feedback, setFeedback] = useState<{ type: 'ok' | 'error'; message: string } | null>(null);
  const [session, setSession] = useState<AuthTokenView | null>(null);
  const [selectedUser, setSelectedUser] = useState<string>('admin1');
  const [passcode, setPasscode] = useState<string>('');

  const [topology, setTopology] = useState<ServiceHealthView[]>([]);
  const [parties, setParties] = useState<PartySnapshot[]>([]);
  const [sharedCodes, setSharedCodes] = useState<CommonCodeDto[]>([]);
  const [products, setProducts] = useState<ProductSpec[]>([]);
  const [offerings, setOfferings] = useState<OfferingSpec[]>([]);
  const [partners, setPartners] = useState<PartnerPolicy[]>([]);
  const [orders, setOrders] = useState<OrderDetailView[]>([]);
  const [resources, setResources] = useState<ResourcePoolView[]>([]);
  const [tasks, setTasks] = useState<TaskView[]>([]);
  const [charges, setCharges] = useState<BillingSummaryView[]>([]);
  const [settlements, setSettlements] = useState<PartnerSettlementRow[]>([]);
  const [cqrsStatus, setCqrsStatus] = useState<CqrsStatusView | null>(null);
  const [tickets, setTickets] = useState<TicketView[]>([]);
  const [outboxByService, setOutboxByService] = useState<Record<ServiceKey, OutboxEventView[]>>({
    'party-crm': [], catalog: [], order: [], billing: [],
  });
  const [dlqByService, setDlqByService] = useState<Record<ServiceKey, DeadLetterEventView[]>>({
    'party-crm': [], catalog: [], order: [], billing: [],
  });

  const loadTopologyOnly = useCallback(async () => {
    try {
      const topo = await nexusApi.getTopology();
      setTopology(topo);
    } catch {
      setTopology([]);
    }
  }, []);

  const loadAll = useCallback(async () => {
    await loadTopologyOnly();
    if (!session) {
      return;
    }
    const results = await Promise.allSettled([
      nexusApi.getParties(),
      nexusApi.getSharedCodes(),
      nexusApi.getProducts(),
      nexusApi.getOfferings(),
      nexusApi.getPartners(),
      nexusApi.getOrders(),
      nexusApi.getResources(),
      nexusApi.getTasks(),
      nexusApi.getBillingCharges(),
      nexusApi.getPartnerSettlements(),
      nexusApi.getBillingCqrsStatus(),
      nexusApi.getTickets(),
      nexusApi.getOutbox('party-crm'),
      nexusApi.getOutbox('catalog'),
      nexusApi.getOutbox('order'),
      nexusApi.getOutbox('billing'),
      nexusApi.getDlq('party-crm'),
      nexusApi.getDlq('catalog'),
      nexusApi.getDlq('order'),
      nexusApi.getDlq('billing'),
    ]);

    setParties(settledItems(results[0] as PromiseSettledResult<PageResult<PartySnapshot>>));
    setSharedCodes(settledValue(results[1] as PromiseSettledResult<CommonCodeDto[]>, []));
    setProducts(settledItems(results[2] as PromiseSettledResult<PageResult<ProductSpec>>));
    setOfferings(settledItems(results[3] as PromiseSettledResult<PageResult<OfferingSpec>>));
    setPartners(settledItems(results[4] as PromiseSettledResult<PageResult<PartnerPolicy>>));
    setOrders(settledItems(results[5] as PromiseSettledResult<PageResult<OrderDetailView>>));
    setResources(settledItems(results[6] as PromiseSettledResult<PageResult<ResourcePoolView>>));
    setTasks(settledItems(results[7] as PromiseSettledResult<PageResult<TaskView>>));
    setCharges(settledItems(results[8] as PromiseSettledResult<PageResult<BillingSummaryView>>));
    setSettlements(settledItems(results[9] as PromiseSettledResult<PageResult<PartnerSettlementRow>>));
    setCqrsStatus(settledValue(results[10] as PromiseSettledResult<CqrsStatusView | null>, null));
    setTickets(settledItems(results[11] as PromiseSettledResult<PageResult<TicketView>>));
    setOutboxByService({
      'party-crm': settledItems(results[12] as PromiseSettledResult<PageResult<OutboxEventView>>),
      catalog: settledItems(results[13] as PromiseSettledResult<PageResult<OutboxEventView>>),
      order: settledItems(results[14] as PromiseSettledResult<PageResult<OutboxEventView>>),
      billing: settledItems(results[15] as PromiseSettledResult<PageResult<OutboxEventView>>),
    });
    setDlqByService({
      'party-crm': settledItems(results[16] as PromiseSettledResult<PageResult<DeadLetterEventView>>),
      catalog: settledItems(results[17] as PromiseSettledResult<PageResult<DeadLetterEventView>>),
      order: settledItems(results[18] as PromiseSettledResult<PageResult<DeadLetterEventView>>),
      billing: settledItems(results[19] as PromiseSettledResult<PageResult<DeadLetterEventView>>),
    });
  }, [loadTopologyOnly, session]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setSession(null);
      setParties([]);
      setOrders([]);
      setCharges([]);
      setFeedback({ type: 'error', message: '세션이 만료되었거나 폐기되었습니다. 다시 로그인해 주세요.' });
    });
    return () => setUnauthorizedHandler(null);
  }, []);

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const auth = await nexusApi.login(selectedUser, passcode);
      setAuthToken(auth.accessToken);
      setSession(auth);
      setFeedback({ type: 'ok', message: `${auth.displayName} (${auth.roles.join(', ')}) JWT 인증 완료` });
    } catch (err) {
      setFeedback({ type: 'error', message: extractErrorMessage(err) });
    }
  };

  const handleLogout = async () => {
    try {
      await nexusApi.logout();
    } catch {
      // Clear local session even if server token is already expired or unreachable.
    } finally {
      setAuthToken(null);
      setSession(null);
      setParties([]);
      setOrders([]);
      setCharges([]);
      setFeedback({ type: 'ok', message: '로그아웃되었습니다. 서버 JWT 블랙리스트 폐기 및 메모리 초기화 완료.' });
    }
  };

  const handleFeedback = (type: 'ok' | 'error', message: string) => setFeedback({ type, message });

  const navItems: Array<{ key: TabKey; label: string; icon: React.ReactNode }> = [
    { key: 'dashboard', label: 'MSA 토폴로지 대시보드', icon: <Activity size={16} /> },
    { key: 'catalog', label: 'Catalog (EPC·오퍼링·파트너)', icon: <Layers size={16} /> },
    { key: 'orders', label: 'Order (무/유선·보상Saga)', icon: <ShoppingCart size={16} /> },
    { key: 'fulfillment', label: 'Fulfillment (자원·현장개통)', icon: <Network size={16} /> },
    { key: 'billing', label: 'Billing (CQRS·정산)', icon: <CreditCard size={16} /> },
    { key: 'crm', label: 'Party · 공통코드 · CRM', icon: <Users size={16} /> },
    { key: 'messaging', label: 'Outbox · DLQ · CQRS 모니터', icon: <Radio size={16} /> },
  ];

  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">
          <h2 className="brand-title">CoreNexus MSA</h2>
          <div className="brand-sub">Zero-Trust JWT + Kafka/Outbox</div>
        </div>
        {navItems.map((item) => (
          <button
            key={item.key}
            type="button"
            className={`nav-btn ${activeTab === item.key ? 'active' : ''}`}
            onClick={() => {
              setFeedback(null);
              setActiveTab(item.key);
            }}
          >
            {item.icon}
            <span>{item.label}</span>
          </button>
        ))}
      </aside>

      <main className="main-area">
        <div className="auth-bar card">
          <div className="auth-status">
            <Lock size={16} />
            {session ? (
              <span>
                인증 주체: <code>{session.displayName}</code> ({session.roles.join(', ')})
              </span>
            ) : (
              <span>Zero-Trust 보호 활성: 역할 계정으로 로그인하면 API가 해제됩니다.</span>
            )}
          </div>
          <form className="auth-form" onSubmit={handleLogin}>
            <select value={selectedUser} onChange={(e) => setSelectedUser(e.target.value)}>
              {ROLE_PRESETS.map((r) => (
                <option key={r.username} value={r.username}>{r.username} - {r.label}</option>
              ))}
            </select>
            <input
              type="password"
              placeholder="패스코드 입력"
              value={passcode}
              onChange={(e) => setPasscode(e.target.value)}
              required
            />
            <button type="submit" className="btn btn-primary">
              {session ? '역할 전환 로그인' : 'JWT 로그인'}
            </button>
            {session && (
              <button type="button" className="btn btn-secondary" onClick={handleLogout}>
                로그아웃
              </button>
            )}
          </form>
        </div>

        {feedback && (
          <div className={`banner ${feedback.type === 'error' ? 'banner-error' : 'banner-ok'}`}>
            {feedback.message}
          </div>
        )}

        {activeTab === 'dashboard' && (
          <DashboardPage
            topology={topology}
            parties={parties}
            products={products}
            orders={orders}
            resources={resources}
            charges={charges}
            cqrsStatus={cqrsStatus}
            onRefresh={() => void loadAll()}
          />
        )}
        {activeTab === 'catalog' && (
          <CatalogOfferingPage
            products={products}
            offerings={offerings}
            partners={partners}
            onReload={loadAll}
            onFeedback={handleFeedback}
          />
        )}
        {activeTab === 'orders' && (
          <OrderWorkbenchPage
            parties={parties}
            products={products}
            offerings={offerings}
            partners={partners}
            orders={orders}
            onReload={loadAll}
            onFeedback={handleFeedback}
          />
        )}
        {activeTab === 'fulfillment' && (
          <FulfillmentMonitorPage
            resources={resources}
            tasks={tasks}
            onReload={loadAll}
            onFeedback={handleFeedback}
          />
        )}
        {activeTab === 'billing' && (
          <BillingPartnerPage
            charges={charges}
            settlements={settlements}
            onReload={loadAll}
            onFeedback={handleFeedback}
          />
        )}
        {activeTab === 'crm' && (
          <CrmPartyPage
            parties={parties}
            sharedCodes={sharedCodes}
            orders={orders}
            tickets={tickets}
            onReload={loadAll}
            onFeedback={handleFeedback}
          />
        )}
        {activeTab === 'messaging' && (
          <MessagingMonitorPage
            topology={topology}
            cqrsStatus={cqrsStatus}
            outboxByService={outboxByService}
            dlqByService={dlqByService}
            onReload={loadAll}
            onFeedback={handleFeedback}
          />
        )}
      </main>
    </div>
  );
};
