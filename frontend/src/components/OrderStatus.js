import React, { useState, useEffect, useCallback } from 'react';
import axios from 'axios';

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

const TERMINAL_STATUSES = new Set(['COMPLETED', 'FAILED', 'COMPENSATED']);

function OrderStatus({ orderId }) {
  const [order, setOrder] = useState(null);
  const [error, setError] = useState(null);

  const fetchStatus = useCallback(async () => {
    try {
      const response = await axios.get(`/api/orders/${orderId}`);
      setOrder(response.data);
      setError(null);
    } catch (err) {
      setError('Failed to fetch order status.');
    }
  }, [orderId]);

  useEffect(() => {
    fetchStatus();
    // Poll every 2 seconds until terminal status
    const interval = setInterval(() => {
      if (order && TERMINAL_STATUSES.has(order.status)) {
        clearInterval(interval);
        return;
      }
      fetchStatus();
    }, 2000);
    return () => clearInterval(interval);
  }, [fetchStatus, order]);

  if (error) return <p style={{ color: 'red' }}>{error}</p>;
  if (!order) return <p>Loading…</p>;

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
      {!TERMINAL_STATUSES.has(order.status) && (
        <p style={{ color: '#888', fontSize: 13 }}>Refreshing automatically…</p>
      )}
    </div>
  );
}

export default OrderStatus;
