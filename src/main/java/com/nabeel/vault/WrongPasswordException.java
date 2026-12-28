package com.nabeel.vault;

/** The master password did not open the vault. */
class WrongPasswordException extends Exception {
    WrongPasswordException() {
        super("Incorrect master password.");
    }
}
