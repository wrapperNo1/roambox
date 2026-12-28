# Roambox

An Android VPN and proxy client that turns its tunnel on, off, or switches profiles by network: **Auto-Tunnel**.

Roambox is an **unofficial, independent fork**. It is not made, endorsed or supported by the sing-box project,
SagerNet, or the WG Tunnel project. Please report problems here, not upstream.

Modified from upstream 1.14.11 (first fork changes: 2026-12-27).

## Auto-Tunnel

Settings > Auto-Tunnel.

- Separate switches and preferred profiles for Wi-Fi, mobile data and Ethernet (priority: Ethernet, Wi-Fi, mobile), plus a default profile.
- Trusted Wi-Fi names or BSSIDs turn the tunnel off.
- Map profiles to Wi-Fi names or BSSIDs. Exact BSSID beats exact name, which beats BSSID wildcard, then name wildcard; the longest pattern wins.
- Wildcards (optional): `*`, `?`, `!` to exclude, `\` to escape.
- A status card shows the current network, what was done and why, with one tap to trust the network.
- Warnings when the Wi-Fi name cannot be read (permission, Location off, Shizuku, root) or battery optimization is on.
- Optionally leaves another connected VPN app alone.
- Stop on no network (after 8 seconds), stop on captive portal, treat unusable Wi-Fi as mobile data, Wi-Fi stop delay, delay on Android Auto, start on boot.
- Wi-Fi name detection: default, legacy, Shizuku or root.
- A manual on/off stays in effect until the device moves to a different network.
- Quick Settings tile, launcher shortcuts, a Turn off button on the notification, and Android Always-on VPN support.

The behaviour follows the [Auto-Tunneling documentation of WG Tunnel](https://wgtunnel.com/docs/auto-tunneling/),
and the screen layout takes its cue from the [WG Tunnel app](https://github.com/wgtunnel/android).
It is a new implementation and contains no WG Tunnel code.

## Credits

Roambox is built on work by others:

- [SagerNet/sing-box-for-android](https://github.com/SagerNet/sing-box-for-android), the upstream app, by nekohasekai (世界) and contributors: iKirby, linsui, xchacha20-poly1305, Conn MyLong, Valdemar, dyhkwong, kaorun, mikinol, 邓超. See the git history, which is kept in full.
- [SagerNet/sing-box](https://github.com/SagerNet/sing-box), the proxy core, and [its contributors](https://github.com/SagerNet/sing-box/graphs/contributors).
- [WG Tunnel](https://github.com/wgtunnel/android) by zaneschepke and contributors, whose Auto-Tunneling design this follows.

## Building

1. Clone [sing-box](https://github.com/SagerNet/sing-box) at tag `v1.14.11` next to this repository, with this repository's directory named (or linked as) `sing-box-for-android`.
2. With Go 1.26, JDK 17 and Android NDK 28.0.13004108: `make lib_install && make lib_android` in `sing-box`.
3. Add `KEYSTORE_PASS`, `ALIAS_NAME`, `ALIAS_PASS` to `local.properties`, put the key at `app/release.keystore`, then run `./gradlew :app:assembleOtherRelease`.

## License

GPL-3.0-or-later, the same as upstream. Changes by the Roambox fork are dated in the git history.

```
Copyright (C) 2022 by nekohasekai <contact-sagernet@sekai.icu>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program. If not, see <http://www.gnu.org/licenses/>.

In addition, no derivative work may use the name or imply association
with this application without prior consent.
```
