package com.nabeel.vault;

/** A storage or data problem that the app reports to the user. */
class VaultException extends RuntimeException {
    VaultException(String message) {
        super(message);
    }

    VaultException(String message, Throwable cause) {
        super(message, cause);
    }
}
