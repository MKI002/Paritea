<div align="center">

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/banner-light.webp" />
  <img src="docs/assets/banner-dark.webp" alt="Paritea: your Unraid server in your pocket. A native Android app for the array, disks, shares, Docker and VMs." width="100%" />
</picture>

<h3>Your Unraid server in your pocket, not its website in a frame.</h3>

<a href="https://github.com/MKI002/Paritea/releases/latest"><b>Download the APK</b></a> ·
<a href="#install">Install</a> ·
<a href="docs/guide.md">Guide</a>

[![Release](https://img.shields.io/github/v/release/MKI002/Paritea?color=e22828&label=release)](https://github.com/MKI002/Paritea/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/MKI002/Paritea/build.yml?branch=main&label=build)](https://github.com/MKI002/Paritea/actions/workflows/build.yml)
[![Android 8+](https://img.shields.io/badge/Android-8%2B-ff8c2f)](#install)
[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-e22828.svg)](LICENSE)

<sub>Unofficial. Unraid® is a trademark of Lime Technology, Inc. Not affiliated.</sub>

<br />
<br />

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/hero-light.webp" />
  <img src="docs/assets/hero-dark.webp" alt="Three phones: array devices and pools, the dashboard with array, processor, memory, network and container pictures, and the Docker list." width="100%" />
</picture>

<br />
<br />

<h2>The tabs you already know.</h2>

<p>Dashboard, Main, Shares, Docker, VMs. Same names, same places, one thumb.</p>

<img src="docs/assets/tour.webp" alt="A short tour: the dashboard, a disk opening on Main, a container's menu on Docker, the VMs tab and the white theme." width="62%" />

<br />
<br />

<h2>Tap a container or a VM, and act.</h2>

<p>Start, stop, restart, pause, update and read logs, with the real pictures from your server.</p>

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/control-light.webp" />
  <img src="docs/assets/control-dark.webp" alt="The menu of a container, the menu of a virtual machine and the list of shares." width="100%" />
</picture>

<br />
<br />

<h2>Why it feels different</h2>

<p><b>It fits your server.</b> No VMs? No VMs tab. Extra pools or a UPS show up by themselves, and you can add several servers.</p>
<p><b>It can't be tapped by accident.</b> Stopping the array takes a long press, so a pocket can't do it.</p>
<p><b>It lets disks sleep.</b> Paritea never asks for anything that would wake a spun-down disk.</p>
<p><b>It stays between you and your server.</b> No account, no cloud, no tracking.</p>

</div>

## Install

You need Android 8 or newer and an Unraid server with the Unraid API: built into Unraid 7.2 and
newer, on older versions it comes with the Unraid Connect plugin.

1. On your phone, open the [latest release](https://github.com/MKI002/Paritea/releases/latest) and tap `Paritea-….apk`.
2. Allow your browser to install apps when Android asks, then tap **Install**.
3. Open Paritea and type your server's address, for example `tower.local`.
4. Sign in and approve the app. Unraid makes a key just for Paritea.

No server at hand? Tap **Look around with a demo server** on the first screen.

> [!TIP]
> Away from home, use Tailscale or WireGuard. Don't forward your server's web interface to the internet.

New versions appear under Releases. [Obtainium](https://github.com/ImranR98/Obtainium) can watch this
repository and update the app for you.

## What it does

| | |
| --- | --- |
| **Dashboard** | Array, processor per core, memory, network, containers, VMs and UPS at a glance |
| **Main** | Every disk and pool with temperature, fill level and errors; start or stop the array; run, pause or cancel a parity check |
| **Shares** | Used space, free space and settings of each share |
| **Docker** | Start, stop, restart, pause, update one or all, logs, autostart, open the WebUI |
| **VMs** | Start, stop, pause, resume, restart, force stop |
| **More** | Notifications, plugins, log files, system facts, several servers, black or white theme |

**What it can't do yet**, because Unraid's API has no way to ask for it: reboot or shut down the
server, start the mover, open a terminal, edit containers or install from Community Applications.
Notifications show up while the app is open, not as push messages.

## Privacy and safety

- The key for your server is encrypted with a key held by the phone's own keystore and is left out of phone backups.
- Paritea only asks for the rights it uses. You can delete its key any time under **Settings → Management Access → API Keys**.
- A self-signed certificate is shown once and then remembered. If it changes, the app refuses to connect.
- Containers with a public icon address load that picture from there, as Unraid's own web page does. Everything else comes from your server.

## Everything else

[Guide: pictures, keys and problems](docs/guide.md) · [Build it yourself](docs/build.md) · [Credits](NOTICE.md)

<br />

<div align="center">

[AGPL-3.0 License](LICENSE)

<sub>Paritea is an independent project. It is not affiliated with, endorsed by, or sponsored by Lime Technology, Inc.
Unraid® is a registered trademark of Lime Technology, Inc. The logos of other apps in the demo belong to their projects.</sub>

</div>
