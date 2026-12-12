// Shared request reservations require the server's atomic database and signer checks.
export function reservePayment() { throw new Error('Payment requests require the shared inbox.') }
export const verifyApproval = reservePayment
export function findPaymentReceipt() { return null }
