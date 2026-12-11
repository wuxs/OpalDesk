/** RFC 3986 authority: IPv6 literals require brackets; IPv4 and hostnames do not. */
export function formatEndpointAuthority(host, port) {
  const value = String(host ?? '').trim();
  const unwrapped = value.startsWith('[') && value.endsWith(']') ? value.slice(1, -1) : value;
  return `${unwrapped.includes(':') ? '[' + unwrapped + ']' : unwrapped}:${port}`;
}
