import React, { useState } from 'react';
import OrderForm from './components/OrderForm';
import OrderStatus from './components/OrderStatus';

function App() {
  const [submittedOrder, setSubmittedOrder] = useState(null);

  return (
    <div style={{ maxWidth: 720, margin: '40px auto', fontFamily: 'sans-serif', padding: '0 16px' }}>
      <h1>Order Processing System</h1>

      <section>
        <h2>Place Order</h2>
        <OrderForm onOrderPlaced={(order) => setSubmittedOrder(order)} />
      </section>

      {submittedOrder && (
        <section style={{ marginTop: 32 }}>
          <h2>Order Status</h2>
          <OrderStatus order={submittedOrder} />
        </section>
      )}
    </div>
  );
}

export default App;
