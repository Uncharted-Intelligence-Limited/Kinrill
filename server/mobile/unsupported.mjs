// KLend's unused Node signer and Orca liquidity pool helpers have no device privileges.
export function readFileSync() { throw new Error('Filesystem access is disabled.') }
