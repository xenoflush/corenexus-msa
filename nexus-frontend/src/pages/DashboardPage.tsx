import React from 'react';
import type {
  BillingSummaryView,
  CqrsStatusView,
  OrderDetailView,
  PartySnapshot,
  ProductSpec,
  ResourcePoolView,
  ServiceHealthView,
} from '../types/nexus';
import { formatWon, StatusBadge } from '../components/StatusBadge';

interface DashboardPageProps {
  topology: ServiceHealthView[];
  parties: PartySnapshot[];
  products: ProductSpec[];
  orders: OrderDetailView[];
  resources: ResourcePoolView[];
  charges: BillingSummaryView[];
  cqrsStatus: CqrsStatusView | null;
  onRefresh: () => void;
}

export const DashboardPage: React.FC<DashboardPageProps> = ({
  topology,
  parties,
  products,
  orders,
  resources,
  charges,
  cqrsStatus,
  onRefresh,
}) => {
  const completedCount = orders.filter((o) => o.orderStatus === 'COMPLETED').length;
  const inProgressCount = orders.filter((o) => o.orderStatus === 'IN_PROGRESS').length;
  const cancelledCount = orders.filter((o) => o.orderStatus === 'CANCELLED').length;
  const availableResources = resources.filter((r) => r.allocStatus === 'AVAILABLE').length;
  const netBilled = charges.reduce((acc, c) => acc + c.proratedAmount, 0);
  const netCommission = charges.reduce((acc, c) => acc + c.partnerCommission, 0);

  return (
    <div>
      <div className="page-header">
        <h1>CoreNexus 차세대 MSA & 메시징 통합 대시보드</h1>
        <button type="button" className="btn btn-secondary" onClick={onRefresh}>
          전체 토폴로지 새로고침
        </button>
      </div>

      <div className="grid-cards">
        <div className="card">
          <div className="kpi-label">전체 청약 (Order-Fulfillment)</div>
          <div className="kpi-value">{orders.length}건</div>
          <div className="kpi-sub">
            완료 {completedCount} · 진행 {inProgressCount} · 취소보상 {cancelledCount}
          </div>
        </div>
        <div className="card">
          <div className="kpi-label">가용 망자원 (Resource Pool)</div>
          <div className="kpi-value">
            {availableResources} / {resources.length}
          </div>
          <div className="kpi-sub">고객 {parties.length} · 상품 {products.length}</div>
        </div>
        <div className="card">
          <div className="kpi-label">순 청구금액 (Billing Ledger)</div>
          <div className="kpi-value">{formatWon(netBilled)}</div>
          <div className="kpi-sub">순 파트너 수수료 {formatWon(netCommission)}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Billing CQRS Read Model 동기화</div>
          <div className="kpi-value">
            {cqrsStatus ? `${cqrsStatus.productRefCount} 상품 / ${cqrsStatus.orderRefCount} 주문` : '-'}
          </div>
          <div className="kpi-sub">
            고객 {cqrsStatus?.partyRefCount ?? 0} · 오퍼링 {cqrsStatus?.offeringRefCount ?? 0} · 파트너 {cqrsStatus?.partnerRefCount ?? 0}
          </div>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>5-Service Bounded-Context MSA 라이브 헬스</h3>
        <div className="domain-grid">
          {topology.map((svc) => (
            <div className="domain-box" key={svc.serviceName}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 6 }}>
                <h4 style={{ margin: 0 }}>{svc.serviceName}</h4>
                <StatusBadge status={svc.status} />
              </div>
              <p>
                Port: <code>:{svc.port}</code>
                <br />
                {svc.domains}
              </p>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};
