import test from 'node:test';import assert from 'node:assert/strict';import {balance,validate} from './ledger.mjs';
const e=(type,paisa)=>({id:'x',party:'p',type,paisa});
test('purchase payment and return',()=>assert.equal(balance([e('purchase',100000),e('payment',25000),e('return',5000)]),70000));
test('advance and refund',()=>assert.equal(balance([e('payment',10000),e('received',3000)]),-7000));
test('settled and resumed',()=>assert.equal(balance([e('purchase',100),e('payment',100),e('purchase',200)]),200));
test('opening receivable',()=>assert.equal(balance([e('opening_receivable',100)]),-100));
test('reject invalid money and types',()=>{for(const x of [e('purchase',0),e('purchase',1.5),e('purchase',-1),e('unknown',1)])assert.throws(()=>validate(x))});
