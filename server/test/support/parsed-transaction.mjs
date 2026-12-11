export function withTransactionIdentity(transaction, signature, slot = 1) {
  return { ...transaction, slot, transaction: { ...transaction.transaction, signatures: [signature] } }
}
