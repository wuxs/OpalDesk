# OpalDesk IPv6 DDNS

## Scope

DDNS is an optional extension to **Interconnect > Share > Public IPv6**. It is hidden when Public IPv6 is disabled. No DDNS requests are made without an enabled config, running BridgeService, connected daemon and enabled public IPv6 share. Switching IPv6 or DDNS off cancels scheduled work and prevents additional requests; an HTTPS write already received by the provider cannot be undone. The DNS record is not deleted on disable. Existing configurations are kept encrypted and resume when the conditions are satisfied again.

No root, additional network listener, relay, VPN, custom provider endpoint, or production provider SDK is introduced.

## Setup

Create a dedicated, enabled AAAA record first and use one hostname/one target AAAA record. Do not edit the selected record concurrently via the provider console while the updater runs. Enter the full ASCII/punycode hostname (e.g. phone.example.com).

| Provider | Configuration | Minimum API scope |
| --- | --- | --- |
| Cloudflare | Hostname, Zone ID, DNS record ID, API Token | Zone DNS read/edit, restricted to the selected zone; DNS Only (gray cloud) |
| Alibaba Cloud DNS | Hostname, existing record ID, AccessKey ID/Secret | alidns:DescribeDomainRecordInfo and alidns:UpdateDomainRecord, restricted to the selected domain |
| Tencent Cloud DNSPod | Hostname, root domain, numeric record ID, SecretId/SecretKey | dnspod:DescribeRecord and dnspod:ModifyRecord, restricted to the selected domain |
| DuckDNS | Existing single subdomain (*.duckdns.org) and account Token | DuckDNS update API; treat the token as sensitive |

Cloudflare record ID can be obtained from its List DNS Records API. Alibaba Cloud and DNSPod record IDs can be obtained from their record-list API / API Explorer. Never use a primary cloud account credential if a narrowly scoped sub-account can be used. DDNS supports existing records only; it does not create/delete records or change unrelated records.

Choose Save & update; the updater queries the target record and changes only its IPv6 value, retaining the TTL and line where the provider API requires those fields. DNSPod keeps the record weight when present. Cloudflare rejects proxied records rather than disabling the proxy automatically. DuckDNS sends explicit ipv6 and does not send ip or clear (the provider's specification disables IPv4 auto-detection when ipv6 is provided).

Status and the last successful update time are available in the card. Update now requests an immediate check. Automatic checks react to physical network changes, with a five-minute fallback check while active; unchanged addresses do not cause provider updates, and failures back off from 30 seconds to at most 15 minutes. The updater follows the existing foreground service lifecycle, and does not restart a killed app or promise updates after the service is stopped by Android. The success timestamp is for the current running updater, not a durable audit log.

Credentials and configuration are AES-GCM encrypted using a non-exportable Android Keystore key; secrets are not passed to the daemon, printed to logs, or restored to Compose saved-instance state. No redirects are followed. A fresh daemon status and local physical-network address check are required before updates.

## Connecting

- Windows/macOS: use hostname and the existing OpalCast port, then reverse QR / existing certificate and approval flow. Use a dedicated AAAA-only hostname, and ensure the endpoint is reachable.
- Web: enter the domain and port; the browser still requires valid HTTPS/WSS certificate trust. DDNS does not provision a TLS certificate.
- Android OpalDesk/OpalCast: a successful update matching the current host address exposes an optional domain pairing QR. Version 2 carries a hostname, full certificate fingerprint and one-time invitation; no permanent token is in the QR. It resolves only public IPv6 for the enrolled domain, rejecting local self-connections, and keeps the fingerprint across later DNS address changes after permanent approval. The original version 1 literal QR remains available for older clients. Very long names may exceed the existing QR capacity; use the literal QR or copy the domain endpoint for desktop.
- DNS TTL, stale resolver caches, multiple AAAA records, operator/firewall policies and IPv4-only networks can affect actual reachability. DDNS is not a NAT traversal mechanism.

## Official API references

- https://developers.cloudflare.com/api/resources/dns/subresources/records/methods/edit/
- https://www.alibabacloud.com/help/zh/dns/api-alidns-2015-01-09-describedomainrecordinfo
- https://www.alibabacloud.com/help/zh/dns/api-alidns-2015-01-09-updatedomainrecord
- https://cloud.tencent.com/document/api/1427/56168
- https://cloud.tencent.com/document/product/1427/56157
- https://www.duckdns.org/spec.jsp

## Validation

JVM tests use a mock HTTPS transport and deterministic signing vectors, with a test-only org.json dependency. No real DNS record, provider credential or account is needed by unit tests. Actual provider account permissions, Android Keystore behavior on physical devices, OEM background service lifecycle and WAN DNS/certificate/QR connection acceptance still require real-device checks.
