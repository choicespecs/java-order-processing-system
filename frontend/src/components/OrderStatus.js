import React from 'react';

const STATUS_COLORS = {
  PENDING: '#888',
  VALIDATING_INVENTORY: '#f0a500',
  INVENTORY_VALIDATED: '#f0a500',
  INVENTORY_RESERVED: '#f0a500',
  PAYMENT_PROCESSED: '#f0a500',
  SHIPMENT_CREATED: '#f0a500',
  NOTIFICATION_SENT: '#f0a500',
  COMPLETED: '#28a745',
  FAILED: '#dc3545',
  COMPENSATING: '#dc3545',
  COMPENSATED: '#6c757d',
};

function OrderStatus({ order }) {
  const color = STATUS_COLORS[order.status] ?? '#333';

  return (
    <div style={{ border: '1px solid #ddd', borderRadius: 8, padding: 16 }}>
      <p><strong>Order ID:</strong> {order.orderId}</p>
      <p>
        <strong>Status:</strong>{' '}
        <span style={{ color, fontWeight: 'bold' }}>{order.status}</span>
      </p>
      {order.message && order.status !== order.message && (
        <p><strong>Message:</strong> {order.message}</p>
      )}
      {order.createdAt && (
        <p><strong>Created:</strong> {new Date(order.createdAt).toLocaleString()}</p>
      )}
    </div>
  );
}

export default OrderStatus;
