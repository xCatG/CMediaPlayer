package com.cattailsw.mediaplayer

import com.hierynomus.ntlm.messages.NtlmNegotiateFlag
import com.hierynomus.ntlm.messages.NtlmNegotiateFlag.*
import com.hierynomus.protocol.commons.Factory
import com.hierynomus.smbj.auth.AuthenticateResponse
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.auth.Authenticator
import com.hierynomus.smbj.auth.NtlmAuthenticator
import com.hierynomus.smbj.connection.ConnectionContext

// In SMBJ 0.15.0 the no-key-exchange fallback can serialize the session key.
// Refuse that negotiation before the authenticator returns a token for transmission.
internal fun protectedExchange(flags: Set<NtlmNegotiateFlag>): Boolean =
    NTLMSSP_NEGOTIATE_KEY_EXCH in flags &&
        (NTLMSSP_NEGOTIATE_SIGN in flags || NTLMSSP_NEGOTIATE_ALWAYS_SIGN in flags)

internal object SmbAuthentication : Factory.Named<Authenticator> {
    override fun getName(): String = NtlmAuthenticator.Factory().name

    override fun create(): Authenticator = object : NtlmAuthenticator() {
        override fun authenticate(context: AuthenticationContext, token: ByteArray?,
                                  connection: ConnectionContext): AuthenticateResponse? {
            val response = super.authenticate(context, token, connection) ?: return null
            if (response.sessionKey != null && !protectedExchange(response.negotiateFlags.orEmpty())) {
                response.sessionKey.fill(0)
                throw SmbFailure("The server doesn’t support protected sign-in.")
            }
            return response
        }
    }
}
