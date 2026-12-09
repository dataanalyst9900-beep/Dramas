package com.maaz.dramatv.data

/** Free Proton VPN server (Canada) used for ARY Digital by default; replaced whenever the user imports their own config. */
object DefaultVpn {
    const val CONF = """[Interface]
PrivateKey = kAPCdAWJDD/GeLocKOjpl7dpdw7uCiDi92wCnd9I93A=
Address = 10.2.0.2/32, 2a07:b944::2:2/128
DNS = 10.2.0.1, 2a07:b944::2:1

[Peer]
PublicKey = 4+452KKZ/BpmTeJ0Ua5YulgtVJKrFlw0AKKo4PtlYxM=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 178.249.214.65:51820
PersistentKeepalive = 25
"""
    fun isAry(title: String) = title.contains("ARY Digital", ignoreCase = true)
}
