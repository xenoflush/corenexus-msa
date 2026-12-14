import React from 'react';

interface StatusBadgeProps {
  status: string;
}

const STATUS_CLASS_MAP: Record<string, string> = {
  UP: 'badge-ok',
  COMPLETED: 'badge-ok',
  ACTIVATED: 'badge-ok',
  ACTIVE: 'badge-ok',
  AVAILABLE: 'badge-ok',
  PAID: 'badge-ok',
  RESOLVED: 'badge-ok',
  PUBLISHED: 'badge-ok',
  BUNDLE_CROSS_DISCOUNT: 'badge-ok',
  INITIAL: 'badge-info',
  CONVERTED: 'badge-info',
  USAGE_METERED: 'badge-info',
  IN_PROGRESS: 'badge-info',
  ALLOCATED: 'badge-info',
  ALLOCATING: 'badge-info',
  INVOICED: 'badge-info',
  ASSIGNED: 'badge-info',
  CLOSED: 'badge-info',
  DRAFT: 'badge-warn',
  PENDING: 'badge-warn',
  RESERVED: 'badge-warn',
  CALCULATED: 'badge-warn',
  OPEN: 'badge-warn',
  RELEASED: 'badge-warn',
  CANCELLED: 'badge-warn',
  CONVERSION_SETTLEMENT: 'badge-warn',
  CANCEL_ADJUSTMENT: 'badge-fail',
  RETIRED: 'badge-fail',
  DOWN: 'badge-fail',
  DEAD_LETTER: 'badge-fail',
  FAILED: 'badge-fail',
  ROLLED_BACK: 'badge-fail',
  SUSPENDED: 'badge-fail',
  TERMINATED: 'badge-fail',
};

export const StatusBadge: React.FC<StatusBadgeProps> = ({ status }) => {
  const tone = STATUS_CLASS_MAP[status] ?? 'badge-info';
  return <span className={`badge ${tone}`}>{status}</span>;
};

export const formatWon = (value: number | null | undefined): string =>
  `${Number(value ?? 0).toLocaleString('ko-KR')}원`;
