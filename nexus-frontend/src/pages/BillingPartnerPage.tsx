import React, { useCallback, useEffect, useState } from 'react';
import type {
  BillingSummaryView,
  ConsolidatedStatementRow,
  PartnerSettlementRow,
  UsageLedgerView,
} from '../types/nexus';
import { formatWon, StatusBadge } from '../components/StatusBadge';
import { extractErrorMessage, nexusApi } from '../api/nexusApi';

interface BillingPartnerPageProps {
  charges: BillingSummaryView[];
  settlements: PartnerSettlementRow[];
  onReload: () => Promise<void>;
  onFeedback: (type: 'ok' | 'error', message: string) => void;
}

export const BillingPartnerPage: React.FC<BillingPartnerPageProps> = ({
  charges,
  settlements,
  onReload,
  onFeedback,
}) => {
  const [statements, setStatements] = useState<ConsolidatedStatementRow[]>([]);
  const [usageLedger, setUsageLedger] = useState<UsageLedgerView[]>([]);
  const [orderNo, setOrderNo] = useState('');
  const [partyId, setPartyId] = useState('');
  const [metricType, setMetricType] = useState<'AI_TOKEN' | 'SLICE_6G_GB' | 'MEDIA_VOD'>('AI_TOKEN');
  const [quantity, setQuantity] = useState('10');

  const loadBillingExtras = useCallback(async () => {
    try {
      const [stmtPage, usagePage] = await Promise.all([
        nexusApi.getConsolidatedStatements(undefined, 0, 20),
        nexusApi.getUsageLedger(0, 20),
      ]);
      setStatements(stmtPage.items);
      setUsageLedger(usagePage.items);
    } catch {
      // Supplementary views wait for auth token or Billing API availability.
    }
  }, []);

  useEffect(() => {
    loadBillingExtras();
  }, [charges, loadBillingExtras]);

  useEffect(() => {
    if (!orderNo && charges.length > 0) {
      setOrderNo(charges[0].orderNo);
      setPartyId(String(charges[0].partyId));
    }
  }, [charges, orderNo]);

  const handleAdvanceStatus = async (chargeId: number, nextStatus: string) => {
    try {
      await nexusApi.updateChargeStatus(chargeId, nextStatus);
      await onReload();
      await loadBillingExtras();
      onFeedback('ok', `청구(#${chargeId}) 상태가 ${nextStatus}로 변경되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleRecordUsage = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const saved = await nexusApi.recordUsage({
        orderNo: orderNo.trim(),
        partyId: Number(partyId),
        metricType,
        quantity: Number(quantity),
      });
      await onReload();
      await loadBillingExtras();
      onFeedback('ok', `종량 과금(${saved.metricType}) ${formatWon(saved.chargeAmount)}이 반영되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleApplyBundleDiscount = async () => {
    try {
      const discount = await nexusApi.applyBundleDiscount({
        partyId: Number(partyId),
        orderNo: orderNo.trim(),
      });
      await onReload();
      await loadBillingExtras();
      onFeedback('ok', `유무선 결합 교차할인(${formatWon(discount.proratedAmount)})이 적용되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  return (
    <div>
      <div className="page-header">
        <h1>Billing Service (8084): 무선 · 유선 · B2B 통합과금 · AI/6G 종량정산</h1>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>AI · 6G 슬라이스 종량 과금 & 유무선 결합 교차할인</h3>
        <form onSubmit={handleRecordUsage}>
          <div className="form-grid">
            <div className="field">
              <label>대상 주문번호</label>
              <input value={orderNo} onChange={(e) => setOrderNo(e.target.value)} required />
            </div>
            <div className="field">
              <label>고객 ID</label>
              <input type="number" min="1" value={partyId} onChange={(e) => setPartyId(e.target.value)} required />
            </div>
            <div className="field">
              <label>측정 지표</label>
              <select
                value={metricType}
                onChange={(e) => setMetricType(e.target.value as 'AI_TOKEN' | 'SLICE_6G_GB' | 'MEDIA_VOD')}
              >
                <option value="AI_TOKEN">AI_TOKEN (AI 어시스턴트 AI 토큰 종량)</option>
                <option value="SLICE_6G_GB">SLICE_6G_GB (6G 슬라이스 GB)</option>
                <option value="MEDIA_VOD">MEDIA_VOD (IPTV 프리미엄 VOD)</option>
              </select>
            </div>
            <div className="field">
              <label>사용 수량</label>
              <input type="number" min="1" value={quantity} onChange={(e) => setQuantity(e.target.value)} required />
            </div>
          </div>
          <div className="btn-row">
            <button type="submit" className="btn btn-primary">종량 과금 산정</button>
            <button type="button" className="btn btn-secondary" onClick={handleApplyBundleDiscount}>
              2회선+ 유무선 교차할인 (-6,000원)
            </button>
          </div>
        </form>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>통합 청구계정 합산 명세 (무선 + 유선/미디어 + B2B)</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>계정ID</th><th>고객명</th><th>청구계정명</th><th>계정유형</th><th>구독·정액 합계</th><th>종량 합계</th><th>총 청구합계</th><th>전표수</th></tr>
            </thead>
            <tbody>
              {statements.map((st) => (
                <tr key={st.accountId}>
                  <td>#{st.accountId}</td>
                  <td>{st.partyName}</td>
                  <td>{st.accountName}</td>
                  <td><code>{st.accountType}</code></td>
                  <td>{formatWon(st.subscriptionTotal)}</td>
                  <td>{formatWon(st.usageTotal)}</td>
                  <td>{formatWon(st.grandTotal)}</td>
                  <td>{st.itemCount}건</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>과금 원장 (초기 과금 · 결합 교차할인 · 전환 정산 · 취소 보상)</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>ID</th><th>브랜드</th><th>유형</th><th>주문번호</th><th>고객(연락처)</th><th>상품</th><th>기본</th><th>할인</th><th>청구액</th><th>수수료</th><th>상태</th><th>처리</th>
              </tr>
            </thead>
            <tbody>
              {charges.map((c) => (
                <tr key={c.chargeId}>
                  <td>#{c.chargeId}</td>
                  <td><code>{c.entityBrand ?? 'MOBILE_BRAND'}</code></td>
                  <td><StatusBadge status={c.chargeType} /></td>
                  <td><code>{c.orderNo}</code></td>
                  <td>{c.partyName} ({c.maskedPhone})</td>
                  <td>{c.productName}</td>
                  <td>{formatWon(c.baseAmount)}</td>
                  <td>{formatWon(c.discountAmount)}</td>
                  <td>{formatWon(c.proratedAmount)}</td>
                  <td>{formatWon(c.partnerCommission)}</td>
                  <td><StatusBadge status={c.chargeStatus} /></td>
                  <td>
                    {c.chargeStatus === 'CALCULATED' && (
                      <button type="button" className="btn btn-primary" onClick={() => handleAdvanceStatus(c.chargeId, 'INVOICED')}>청구발행</button>
                    )}
                    {c.chargeStatus === 'INVOICED' && (
                      <button type="button" className="btn btn-success" onClick={() => handleAdvanceStatus(c.chargeId, 'PAID')}>수납완료</button>
                    )}
                    {c.chargeStatus === 'PAID' && '-'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>AI / 6G / 미디어 종량 과금 원장</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>사용ID</th><th>주문번호</th><th>브랜드</th><th>지표</th><th>수량</th><th>단가</th><th>청구액</th><th>월</th></tr>
            </thead>
            <tbody>
              {usageLedger.map((u) => (
                <tr key={u.usageId}>
                  <td><code>{u.usageId}</code></td>
                  <td><code>{u.orderNo}</code></td>
                  <td><code>{u.entityBrand}</code></td>
                  <td><code>{u.metricType}</code></td>
                  <td>{u.quantity}</td>
                  <td>{formatWon(u.unitPrice)}</td>
                  <td>{formatWon(u.chargeAmount)}</td>
                  <td>{u.billingYm}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>파트너 정산 집계 (Billing 로컬 CQRS MyBatis 리포트)</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>파트너코드</th><th>파트너명</th><th>채널</th><th>수수료율</th><th>개통건수</th><th>순 매출기여</th><th>순 수수료</th></tr>
            </thead>
            <tbody>
              {settlements.map((s) => (
                <tr key={s.partnerCode}>
                  <td><code>{s.partnerCode}</code></td>
                  <td>{s.partnerName}</td>
                  <td>{s.channelType}</td>
                  <td>{s.commissionRate}%</td>
                  <td>{s.orderCount}건</td>
                  <td>{formatWon(s.totalProratedRevenue)}</td>
                  <td>{formatWon(s.totalCommissionAmount)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
