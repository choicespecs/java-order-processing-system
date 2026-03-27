import React, { useState } from 'react';
import axios from 'axios';

const DEFAULT_ITEM = { productId: '', productName: '', quantity: 1, unitPrice: '' };

function OrderForm({ onOrderPlaced }) {
  const [customerId, setCustomerId] = useState('');
  const [shippingAddress, setShippingAddress] = useState('');
  const [items, setItems] = useState([{ ...DEFAULT_ITEM }]);
  const [error, setError] = useState(null);
  const [submitting, setSubmitting] = useState(false);

  const addItem = () => setItems([...items, { ...DEFAULT_ITEM }]);

  const updateItem = (index, field, value) => {
    const updated = items.map((item, i) => i === index ? { ...item, [field]: value } : item);
    setItems(updated);
  };

  const removeItem = (index) => setItems(items.filter((_, i) => i !== index));

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);

    const payload = {
      customerId,
      shippingAddress,
      idempotencyKey: `${customerId}-${Date.now()}`,
      items: items.map(item => ({
        ...item,
        quantity: parseInt(item.quantity, 10),
        unitPrice: parseFloat(item.unitPrice),
      })),
    };

    try {
      const response = await axios.post('/api/orders', payload);
      onOrderPlaced(response.data.orderId);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to place order. Please try again.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <form onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <label>
        Customer ID
        <input
          required
          value={customerId}
          onChange={e => setCustomerId(e.target.value)}
          placeholder="CUST-001"
          style={inputStyle}
        />
      </label>

      <label>
        Shipping Address
        <input
          required
          value={shippingAddress}
          onChange={e => setShippingAddress(e.target.value)}
          placeholder="123 Main St, Springfield"
          style={inputStyle}
        />
      </label>

      <fieldset style={{ padding: 12 }}>
        <legend>Items</legend>
        {items.map((item, index) => (
          <div key={index} style={{ display: 'flex', gap: 8, marginBottom: 8, flexWrap: 'wrap' }}>
            <input required placeholder="Product ID" value={item.productId}
              onChange={e => updateItem(index, 'productId', e.target.value)} style={{ flex: 1, minWidth: 100 }} />
            <input required placeholder="Name" value={item.productName}
              onChange={e => updateItem(index, 'productName', e.target.value)} style={{ flex: 2, minWidth: 120 }} />
            <input required type="number" min="1" placeholder="Qty" value={item.quantity}
              onChange={e => updateItem(index, 'quantity', e.target.value)} style={{ width: 60 }} />
            <input required type="number" min="0" step="0.01" placeholder="Unit Price" value={item.unitPrice}
              onChange={e => updateItem(index, 'unitPrice', e.target.value)} style={{ width: 100 }} />
            {items.length > 1 && (
              <button type="button" onClick={() => removeItem(index)}>✕</button>
            )}
          </div>
        ))}
        <button type="button" onClick={addItem} style={{ marginTop: 4 }}>+ Add Item</button>
      </fieldset>

      {error && <p style={{ color: 'red' }}>{error}</p>}

      <button type="submit" disabled={submitting} style={{ padding: '10px 24px', cursor: 'pointer' }}>
        {submitting ? 'Placing Order…' : 'Place Order'}
      </button>
    </form>
  );
}

const inputStyle = { display: 'block', width: '100%', padding: 8, marginTop: 4, boxSizing: 'border-box' };

export default OrderForm;
