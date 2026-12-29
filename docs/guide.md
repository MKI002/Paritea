# Guide

## Connecting

Type the address you use for the web interface. Paritea tries `https` first, then `http`, and follows
Unraid's own redirect to its `myunraid.net` address if you use one.

**Sign in and approve** opens your server's own approval page. Your password goes to your server only
and is not stored.

**Or paste a key.** Make one under **Settings → Management Access → API Keys**. It needs to read and
update array, Docker, VMs and notifications, and to read info, shares, vars, logs and config.
With fewer rights the app still works and hides what it can't see.

## Pictures of containers and VMs

Unraid's API hands out only the icon *address* of a container, and nothing for VMs. So:

| Icon | How Paritea gets it |
| --- | --- |
| Container icon with a public `https://…` address | Loads by itself |
| Container icon from a file on the server (`file:///…`) | Copied from your server once, right after you sign in |
| VM icon | Copied from your server once, right after you sign in |
| Not found | A tile with the first letters |

If you connected with a pasted key, open **More → Pictures** and sign in once. Do the same after
changing an icon. The pictures are kept on the phone, and the sign-in is thrown away again.

## Older versions of the Unraid API

Paritea asks which features your server knows and leaves out the rest. For example, container restart
needs API 4.36 or newer, live network speed 4.35, temperatures of the processor 4.30.

## Problems

| You see | Try |
| --- | --- |
| "The server does not answer" or "Can't reach the server" | Are phone and server in the same network, or is your VPN on? |
| "No server with this name was found" | Use the IP address instead of the name |
| "The server refused the API key" | The key may have been deleted. Remove the server in the app and connect again |
| "The secure connection failed" | The certificate changed. Remove the server in the app and add it again to check the new one |
| An update takes very long | Large images keep downloading on the server; the app looks again until it is done |
| The array wants a passphrase | Encrypted array: type it in the app. It is sent to your server and not stored |
