import React, { useEffect, useState } from 'react';
import type { OfferingSpec, PartnerPolicy, ProductSpec } from '../types/nexus';
import { formatWon, StatusBadge } from '../components/StatusBadge';
import { extractErrorMessage, nexusApi } from '../api/nexusApi';

interface CatalogOfferingPageProps {
  products: ProductSpec[];
  offerings: OfferingSpec[];
  partners: PartnerPolicy[];
  onReload: () => Promise<void>;
  onFeedback: (type: 'ok' | 'error', message: string) => void;
}

export const CatalogOfferingPage: React.FC<CatalogOfferingPageProps> = ({
  products,
  offerings,
  partners,
  onReload,
  onFeedback,
}) => {
  const [lineFilter, setLineFilter] = useState<string>('ALL');
  const [productCode, setProductCode] = useState('');
  const [productName, setProductName] = useState('');
  const [lineType, setLineType] = useState('WIRELESS');
  const [monthlyFee, setMonthlyFee] = useState('49000');
  const [cfsSpecCode, setCfsSpecCode] = useState('CFS-5G-NEW');
  const [rfsSpecCode, setRfsSpecCode] = useState('RFS-MSISDN-5G');
  const [entityBrand, setEntityBrand] = useState('MOBILE_BRAND');
  const [pricingModel, setPricingModel] = useState('FLAT');
  const [unitPrice, setUnitPrice] = useState('0');
  const [lifecycleStatus, setLifecycleStatus] = useState('DRAFT');
  const [selectedBundleCode, setSelectedBundleCode] = useState('');
  const [componentCode, setComponentCode] = useState('');
  const [componentSortOrder, setComponentSortOrder] = useState('1');
  const [componentRequired, setComponentRequired] = useState(true);

  const bundleProducts = products.filter((p) => p.lineType === 'BUNDLE');
  const componentCandidates = products.filter((p) => p.lineType !== 'BUNDLE');
  const activeBundle = bundleProducts.find((b) => b.productCode === selectedBundleCode) ?? null;

  useEffect(() => {
    if (!selectedBundleCode && bundleProducts.length > 0) {
      setSelectedBundleCode(bundleProducts[0].productCode);
    }
    if (!componentCode && componentCandidates.length > 0) {
      setComponentCode(componentCandidates[0].productCode);
    }
  }, [bundleProducts, componentCandidates, selectedBundleCode, componentCode]);

  const filteredProducts =
    lineFilter === 'ALL' ? products : products.filter((p) => p.lineType === lineFilter);

  const handleCreateProduct = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await nexusApi.createProduct({
        productCode: productCode.trim(),
        productName: productName.trim(),
        lineType,
        monthlyFee: Number(monthlyFee),
        cfsSpecCode: cfsSpecCode.trim(),
        rfsSpecCode: rfsSpecCode.trim(),
        entityBrand,
        pricingModel,
        unitPrice: Number(unitPrice),
        lifecycleStatus,
      });
      setProductCode('');
      setProductName('');
      await onReload();
      onFeedback('ok', '신규 EPC 상품 등록 및 Outbox 이벤트가 발행되었습니다.');
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handlePublish = async (code: string) => {
    try {
      await nexusApi.publishProduct(code);
      await onReload();
      onFeedback('ok', `상품(${code})이 대리점 및 주문 채널(Caffeine 캐시 즉시 무효화)에 배포되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleRetire = async (code: string) => {
    try {
      await nexusApi.retireProduct(code);
      await onReload();
      onFeedback('ok', `상품(${code})이 판매 종료(RETIRED) 처리되어 주문 채널 캐시에서 제외되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleAddComponent = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedBundleCode || !componentCode) {
      return;
    }
    try {
      await nexusApi.addBundleComponent(selectedBundleCode, {
        componentProductCode: componentCode,
        sortOrder: Number(componentSortOrder),
        required: componentRequired,
      });
      await onReload();
      onFeedback('ok', `결합 상품(${selectedBundleCode})에 구성품(${componentCode})이 추가되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleRemoveComponent = async (bundleCode: string, compCode: string) => {
    try {
      await nexusApi.removeBundleComponent(bundleCode, compCode);
      await onReload();
      onFeedback('ok', `결합 상품(${bundleCode})에서 구성품(${compCode})이 제거되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  return (
    <div>
      <div className="page-header">
        <h1>Catalog Service (8082): EPC · 유선/IPTV · AI/6G · Offering</h1>
      </div>

      <div className="card">
        <div className="page-header" style={{ marginBottom: 12 }}>
          <h3 style={{ margin: 0 }}>EPC 상품 목록</h3>
          <div className="btn-row">
            {['ALL', 'WIRELESS', 'WIRED', 'BUNDLE', 'MEDIA_IPTV', 'AI_SUBSCRIPTION', 'SLICE_6G'].map((type) => (
              <button
                key={type}
                type="button"
                className={`btn ${lineFilter === type ? 'btn-primary' : 'btn-secondary'}`}
                onClick={() => setLineFilter(type)}
              >
                {type}
              </button>
            ))}
          </div>
        </div>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>상품코드</th><th>브랜드</th><th>상품명</th><th>유형</th><th>과금</th><th>월정액</th><th>구성/CFS·RFS</th><th>라이프사이클</th><th>배포</th>
              </tr>
            </thead>
            <tbody>
              {filteredProducts.map((p) => (
                <tr key={p.productCode}>
                  <td><code>{p.productCode}</code></td>
                  <td><code>{p.entityBrand ?? 'MOBILE_BRAND'}</code></td>
                  <td>{p.productName}</td>
                  <td>{p.lineType}</td>
                  <td>{p.pricingModel ?? 'FLAT'}{p.unitPrice ? ` (${formatWon(p.unitPrice)})` : ''}</td>
                  <td>{formatWon(p.monthlyFee)}</td>
                  <td>
                    {p.components && p.components.length > 0
                      ? p.components.map((c) => c.componentProductCode).join(' + ')
                      : `${p.cfsSpecCode} / ${p.rfsSpecCode}`}
                  </td>
                  <td><StatusBadge status={p.lifecycleStatus ?? (p.active ? 'PUBLISHED' : 'DRAFT')} /></td>
                  <td>
                    {p.lifecycleStatus === 'PUBLISHED' ? (
                      <div className="btn-row">
                        <span>v{p.productVersion ?? 1}</span>
                        <button type="button" className="btn btn-secondary" onClick={() => handleRetire(p.productCode)}>
                          판매종료
                        </button>
                      </div>
                    ) : p.lifecycleStatus === 'RETIRED' ? (
                      <span>종료됨</span>
                    ) : (
                      <button type="button" className="btn btn-primary" onClick={() => handlePublish(p.productCode)}>
                        즉시 배포
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>신규 EPC 상품 등록 (Draft/Publish → Caffeine 즉시 캐시 무효화)</h3>
        <form onSubmit={handleCreateProduct}>
          <div className="form-grid">
            <div className="field"><label>상품코드</label><input value={productCode} onChange={(e) => setProductCode(e.target.value)} required /></div>
            <div className="field"><label>상품명</label><input value={productName} onChange={(e) => setProductName(e.target.value)} required /></div>
            <div className="field">
              <label>회선유형</label>
              <select value={lineType} onChange={(e) => setLineType(e.target.value)}>
                <option value="WIRELESS">WIRELESS</option>
                <option value="WIRED">WIRED</option>
                <option value="BUNDLE">BUNDLE</option>
                <option value="MEDIA_IPTV">MEDIA_IPTV</option>
                <option value="AI_SUBSCRIPTION">AI_SUBSCRIPTION</option>
                <option value="SLICE_6G">SLICE_6G</option>
              </select>
            </div>
            <div className="field">
              <label>법인/브랜드</label>
              <select value={entityBrand} onChange={(e) => setEntityBrand(e.target.value)}>
                <option value="MOBILE_BRAND">MOBILE_BRAND</option>
                <option value="WIRELINE_MEDIA_BRAND">WIRELINE_MEDIA_BRAND</option>
                <option value="B2B_LINK_BRAND">B2B_LINK_BRAND</option>
              </select>
            </div>
            <div className="field">
              <label>과금방식</label>
              <select value={pricingModel} onChange={(e) => setPricingModel(e.target.value)}>
                <option value="FLAT">FLAT</option>
                <option value="SUBSCRIPTION">SUBSCRIPTION</option>
                <option value="USAGE_TIER">USAGE_TIER</option>
              </select>
            </div>
            <div className="field"><label>월정액</label><input type="number" min="0" value={monthlyFee} onChange={(e) => setMonthlyFee(e.target.value)} required /></div>
            <div className="field"><label>종량단가</label><input type="number" min="0" value={unitPrice} onChange={(e) => setUnitPrice(e.target.value)} /></div>
            <div className="field"><label>CFS 스펙</label><input value={cfsSpecCode} onChange={(e) => setCfsSpecCode(e.target.value)} required /></div>
            <div className="field"><label>RFS 스펙</label><input value={rfsSpecCode} onChange={(e) => setRfsSpecCode(e.target.value)} required /></div>
            <div className="field">
              <label>초기 배포상태</label>
              <select value={lifecycleStatus} onChange={(e) => setLifecycleStatus(e.target.value)}>
                <option value="DRAFT">DRAFT (검증중)</option>
                <option value="PUBLISHED">PUBLISHED (즉시판매)</option>
              </select>
            </div>
          </div>
          <button type="submit" className="btn btn-primary">상품 등록 및 이벤트 발행</button>
        </form>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>결합 상품(BUNDLE) 구성품 관리</h3>
        {bundleProducts.length === 0 ? (
          <p>등록된 BUNDLE 상품이 없습니다.</p>
        ) : (
          <>
            <form onSubmit={handleAddComponent} style={{ marginBottom: 14 }}>
              <div className="form-grid">
                <div className="field">
                  <label>결합 상품</label>
                  <select value={selectedBundleCode} onChange={(e) => setSelectedBundleCode(e.target.value)}>
                    {bundleProducts.map((b) => (
                      <option key={b.productCode} value={b.productCode}>{b.productCode} ({b.productName})</option>
                    ))}
                  </select>
                </div>
                <div className="field">
                  <label>추가 구성품</label>
                  <select value={componentCode} onChange={(e) => setComponentCode(e.target.value)}>
                    {componentCandidates.map((c) => (
                      <option key={c.productCode} value={c.productCode}>{c.productCode} ({c.lineType})</option>
                    ))}
                  </select>
                </div>
                <div className="field">
                  <label>정렬 순서</label>
                  <input type="number" min="1" value={componentSortOrder} onChange={(e) => setComponentSortOrder(e.target.value)} />
                </div>
                <div className="field">
                  <label>필수 여부</label>
                  <select value={componentRequired ? 'Y' : 'N'} onChange={(e) => setComponentRequired(e.target.value === 'Y')}>
                    <option value="Y">필수</option>
                    <option value="N">선택</option>
                  </select>
                </div>
              </div>
              <button type="submit" className="btn btn-primary">구성품 추가</button>
            </form>
            <div className="table-wrap">
              <table>
                <thead><tr><th>구성품 코드</th><th>유형</th><th>CFS / RFS</th><th>순서</th><th>필수</th><th>해제</th></tr></thead>
                <tbody>
                  {(activeBundle?.components ?? []).map((comp) => (
                    <tr key={comp.componentProductCode}>
                      <td><code>{comp.componentProductCode}</code></td>
                      <td>{comp.lineType ?? '-'}</td>
                      <td>{`${comp.cfsSpecCode ?? '-'} / ${comp.rfsSpecCode ?? '-'}`}</td>
                      <td>{comp.sortOrder}</td>
                      <td>{comp.required ? 'Y' : 'N'}</td>
                      <td>
                        <button
                          type="button"
                          className="btn btn-secondary"
                          onClick={() => activeBundle && handleRemoveComponent(activeBundle.productCode, comp.componentProductCode)}
                        >
                          제거
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        )}
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>Marketing & Offering · Partner 정책</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>구분</th><th>코드</th><th>명칭</th><th>대상/채널</th><th>할인/수수료율</th></tr>
            </thead>
            <tbody>
              {offerings.map((o) => (
                <tr key={o.offeringCode}>
                  <td>OFFERING</td>
                  <td><code>{o.offeringCode}</code></td>
                  <td>{o.offeringName}</td>
                  <td>{o.targetProductCode}</td>
                  <td>{o.discountRate}%</td>
                </tr>
              ))}
              {partners.map((pt) => (
                <tr key={pt.partnerCode}>
                  <td>PARTNER</td>
                  <td><code>{pt.partnerCode}</code></td>
                  <td>{pt.partnerName}</td>
                  <td>{pt.channelType}</td>
                  <td>{pt.commissionRate}%</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
