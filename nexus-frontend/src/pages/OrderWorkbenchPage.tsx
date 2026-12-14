import React, { useEffect, useState } from 'react';
import type {
  BillingAccountDto,
  NexusOrderChannel,
  OfferingSpec,
  OrderDetailView,
  PartnerPolicy,
  PartySnapshot,
  ProductSpec,
} from '../types/nexus';
import { StatusBadge } from '../components/StatusBadge';
import { extractErrorMessage, nexusApi } from '../api/nexusApi';

interface OrderWorkbenchPageProps {
  parties: PartySnapshot[];
  products: ProductSpec[];
  offerings: OfferingSpec[];
  partners: PartnerPolicy[];
  orders: OrderDetailView[];
  onReload: () => Promise<void>;
  onFeedback: (type: 'ok' | 'error', message: string) => void;
}

const buildIdempotencyKey = () =>
  `KEY-${Date.now()}-${Math.random().toString(36).slice(2, 7).toUpperCase()}`;

export const OrderWorkbenchPage: React.FC<OrderWorkbenchPageProps> = ({
  parties,
  products,
  offerings,
  partners,
  orders,
  onReload,
  onFeedback,
}) => {
  const [orderChannel, setOrderChannel] = useState<NexusOrderChannel>('WIRELESS');
  const [partyId, setPartyId] = useState<string>('');
  const [billingAccountId, setBillingAccountId] = useState<string>('');
  const [partyAccounts, setPartyAccounts] = useState<BillingAccountDto[]>([]);
  const [productCode, setProductCode] = useState<string>('');
  const [offeringCode, setOfferingCode] = useState<string>('');
  const [partnerCode, setPartnerCode] = useState<string>('');
  const [orderType, setOrderType] = useState<string>('NEW');
  const [sourceOrderNo, setSourceOrderNo] = useState<string>('');
  const [idempotencyKey, setIdempotencyKey] = useState<string>(buildIdempotencyKey);

  const [installZip, setInstallZip] = useState('04550');
  const [installAddress, setInstallAddress] = useState('서울 중구 마른내로 27 타워107');
  const [preferredDate, setPreferredDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [cpeModelCode, setCpeModelCode] = useState('ONT-AX6000');
  const [lineCheckPass, setLineCheckPass] = useState(true);
  const [feasibilityNote, setFeasibilityNote] = useState<string | null>(null);

  const handleVerifyWiredFeasibility = async () => {
    try {
      const result = await nexusApi.checkWiredFeasibility(installZip, cpeModelCode);
      setLineCheckPass(result.feasible);
      setFeasibilityNote(`${result.reason} (가용 포트 ${result.availableWiredPorts}개)`);
    } catch (err) {
      setFeasibilityNote(extractErrorMessage(err));
    }
  };

  const compatibleProducts = products.filter(
    (p) => p.active && (p.lineType === orderChannel || p.lineType === 'BUNDLE')
  );

  const selectedProduct = products.find((p) => p.productCode === productCode);
  const requiresWiredSpec =
    orderChannel === 'WIRED' ||
    (selectedProduct?.lineType === 'BUNDLE' &&
      (selectedProduct.components?.some((c) => c.lineType === 'WIRED') ?? false));

  const convertibleOrders = orders.filter(
    (o) => o.partyId === Number(partyId) && o.orderStatus === 'COMPLETED'
  );

  useEffect(() => {
    if (!partyId && parties.length > 0) {
      setPartyId(String(parties[0].partyId));
    }
  }, [parties, partyId]);

  useEffect(() => {
    if (!partyId) {
      return;
    }
    nexusApi
      .getBillingAccounts(Number(partyId))
      .then((accounts) => {
        setPartyAccounts(accounts);
        if (accounts.length > 0) {
          setBillingAccountId(String(accounts[0].accountId));
        } else {
          setBillingAccountId('');
        }
      })
      .catch(() => {
        setPartyAccounts([]);
        setBillingAccountId('');
      });
  }, [partyId]);

  useEffect(() => {
    if (compatibleProducts.length > 0 && !compatibleProducts.some((p) => p.productCode === productCode)) {
      setProductCode(compatibleProducts[0].productCode);
    }
  }, [compatibleProducts, productCode]);

  useEffect(() => {
    if (orderType !== 'NEW' && convertibleOrders.length > 0 && !convertibleOrders.some((o) => o.orderNo === sourceOrderNo)) {
      setSourceOrderNo(convertibleOrders[0].orderNo);
    }
  }, [orderType, convertibleOrders, sourceOrderNo]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const created = await nexusApi.createOrder({
        idempotencyKey,
        partyId: Number(partyId),
        productCode,
        offeringCode: offeringCode || null,
        partnerCode: partnerCode || null,
        orderChannel,
        orderType,
        billingAccountId: billingAccountId ? Number(billingAccountId) : null,
        sourceOrderNo: orderType !== 'NEW' && sourceOrderNo ? sourceOrderNo : null,
        wiredSpec: requiresWiredSpec
          ? { installZip, installAddress, preferredDate, cpeModelCode, lineCheckPass }
          : null,
      });
      await onReload();
      setIdempotencyKey(buildIdempotencyKey());
      onFeedback(
        created.orderStatus === 'FAILED' ? 'error' : 'ok',
        `주문(${created.orderNo}) 결과: ${created.orderStatus} · SO ${created.serviceOrders?.length ?? 1}건 · Outbox 발행 완료`
      );
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleCancelSaga = async (orderNo: string) => {
    try {
      await nexusApi.cancelOrder(orderNo, '운영자 당일 취소 보상 Saga 실행');
      await onReload();
      onFeedback('ok', `주문(${orderNo}) 당일 취소 보상 Saga(자원 회수 + 음수 과금 전표)가 발행되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  return (
    <div>
      <div className="page-header">
        <h1>Order-Fulfillment (8083): 유무선 · BUNDLE 1:N 분해 · 원스톱 전환</h1>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>신규/변경/원스톱 전환 청약 (Resilience4j + All-or-Nothing + Transactional Outbox)</h3>
        <form onSubmit={handleSubmit}>
          <div className="form-grid">
            <div className="field">
              <label>청약 채널</label>
              <select value={orderChannel} onChange={(e) => setOrderChannel(e.target.value as NexusOrderChannel)}>
                <option value="WIRELESS">WIRELESS (무선 즉시개통)</option>
                <option value="WIRED">WIRED (유선 현장개통)</option>
                <option value="BUNDLE">BUNDLE (1:N 결합 분해개통)</option>
                <option value="MEDIA_IPTV">MEDIA_IPTV (IPTV / CATV)</option>
                <option value="AI_SUBSCRIPTION">AI_SUBSCRIPTION (AI 구독)</option>
                <option value="SLICE_6G">SLICE_6G (6G 슬라이스 B2B)</option>
              </select>
            </div>
            <div className="field">
              <label>고객</label>
              <select value={partyId} onChange={(e) => setPartyId(e.target.value)} required>
                {parties.map((p) => (
                  <option key={p.partyId} value={p.partyId}>{p.partyName} ({p.status})</option>
                ))}
              </select>
            </div>
            <div className="field">
              <label>통합 청구계정</label>
              <select value={billingAccountId} onChange={(e) => setBillingAccountId(e.target.value)}>
                <option value="">기본 계정 자동매핑</option>
                {partyAccounts.map((a) => (
                  <option key={a.accountId} value={a.accountId}>
                    #{a.accountId} {a.accountName} ({a.accountType})
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <label>상품</label>
              <select value={productCode} onChange={(e) => setProductCode(e.target.value)} required>
                {compatibleProducts.map((p) => (
                  <option key={p.productCode} value={p.productCode}>
                    {p.productName} ({p.productCode} · {p.lifecycleStatus ?? 'PUBLISHED'})
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <label>오퍼링</label>
              <select value={offeringCode} onChange={(e) => setOfferingCode(e.target.value)}>
                <option value="">미적용</option>
                {offerings
                  .filter((o) => o.targetProductCode === '*' || o.targetProductCode === productCode)
                  .map((o) => (
                    <option key={o.offeringCode} value={o.offeringCode}>{o.offeringName} ({o.discountRate}%)</option>
                  ))}
              </select>
            </div>
            <div className="field">
              <label>파트너</label>
              <select value={partnerCode} onChange={(e) => setPartnerCode(e.target.value)}>
                <option value="">직영</option>
                {partners.map((pt) => (
                  <option key={pt.partnerCode} value={pt.partnerCode}>{pt.partnerName}</option>
                ))}
              </select>
            </div>
            <div className="field">
              <label>유형</label>
              <select value={orderType} onChange={(e) => setOrderType(e.target.value)}>
                <option value="NEW">NEW (신규)</option>
                <option value="CHANGE">CHANGE (자원승계 변경)</option>
                <option value="ONE_STOP_CONVERSION">ONE_STOP_CONVERSION (원스톱 전환)</option>
              </select>
            </div>
            {orderType !== 'NEW' && (
              <div className="field">
                <label>대상 원주문 (sourceOrderNo)</label>
                <select value={sourceOrderNo} onChange={(e) => setSourceOrderNo(e.target.value)} required>
                  {convertibleOrders.map((o) => (
                    <option key={o.orderNo} value={o.orderNo}>
                      {o.orderNo} ({o.productCode})
                    </option>
                  ))}
                </select>
              </div>
            )}
            <div className="field">
              <label>멱등키</label>
              <input value={idempotencyKey} onChange={(e) => setIdempotencyKey(e.target.value)} required />
            </div>
          </div>

          {requiresWiredSpec && (
            <div className="card" style={{ background: '#f8fafc', marginBottom: 14 }}>
              <h4 style={{ marginTop: 0 }}>유선 설치 정보 (Product Order_유선 / 유무선 BUNDLE 포함)</h4>
              <div className="form-grid">
                <div className="field"><label>우편번호</label><input value={installZip} onChange={(e) => setInstallZip(e.target.value)} required /></div>
                <div className="field"><label>설치주소</label><input value={installAddress} onChange={(e) => setInstallAddress(e.target.value)} required /></div>
                <div className="field"><label>희망일</label><input type="date" value={preferredDate} onChange={(e) => setPreferredDate(e.target.value)} required /></div>
                <div className="field"><label>CPE 모델</label><input value={cpeModelCode} onChange={(e) => setCpeModelCode(e.target.value)} required /></div>
                <div className="field">
                  <label>선로 가용성 (서버 검증)</label>
                  <div className="btn-row">
                    <select value={lineCheckPass ? 'Y' : 'N'} onChange={(e) => setLineCheckPass(e.target.value === 'Y')}>
                      <option value="Y">PASS</option>
                      <option value="N">FAIL</option>
                    </select>
                    <button type="button" className="btn btn-secondary" onClick={handleVerifyWiredFeasibility}>
                      포트 실조회
                    </button>
                  </div>
                  {feasibilityNote && <small>{feasibilityNote}</small>}
                </div>
              </div>
            </div>
          )}

          <button type="submit" className="btn btn-primary">청약 접수</button>
        </form>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>주문 및 1:N 서비스오더 · 자원 할당 · 보상 Saga 이력</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>주문번호</th><th>채널 / 유형</th><th>상품코드</th><th>주문상태</th><th>서비스오더 (1:N)</th><th>할당자원</th><th>비고</th><th>보상 Saga</th>
              </tr>
            </thead>
            <tbody>
              {orders.map((o) => (
                <tr key={o.orderNo}>
                  <td>
                    <code>{o.orderNo}</code>
                    {o.sourceOrderNo && <div><small>원주문: {o.sourceOrderNo}</small></div>}
                  </td>
                  <td>{o.orderChannel} / {o.orderType}</td>
                  <td><code>{o.productCode}</code></td>
                  <td><StatusBadge status={o.orderStatus} /></td>
                  <td>
                    {o.serviceOrders && o.serviceOrders.length > 0 ? (
                      o.serviceOrders.map((so) => (
                        <div key={so.serviceOrderNo}>
                          <code>{so.serviceOrderNo}</code> <StatusBadge status={so.serviceStatus} />
                        </div>
                      ))
                    ) : (
                      <code>{o.serviceOrderNo ?? '-'}</code>
                    )}
                  </td>
                  <td>
                    {o.allocatedResources && o.allocatedResources.length > 0
                      ? o.allocatedResources.map((r) => <div key={r}><code>{r}</code></div>)
                      : '-'}
                  </td>
                  <td>{o.failureReason ?? (o.wiredDetail ? o.wiredDetail.maskedInstallAddress : '-')}</td>
                  <td>
                    {o.orderStatus === 'COMPLETED' ? (
                      <button
                        type="button"
                        className="btn btn-danger"
                        onClick={() => handleCancelSaga(o.orderNo)}
                      >
                        당일 취소 보상
                      </button>
                    ) : '-'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
