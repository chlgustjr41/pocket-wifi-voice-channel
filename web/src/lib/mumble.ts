const strict = (part: string) =>
  encodeURIComponent(part).replace(/[!'()*]/g, (c) => `%${c.charCodeAt(0).toString(16).toUpperCase()}`);

/** `mumble://<name>:<password>@<address>:<port>/` with every part percent-encoded. */
export function mumbleUrl(name: string, password: string, address: string, port: number): string {
  const host = address.includes(':') && !address.startsWith('[') ? `[${address}]` : address;
  return `mumble://${strict(name)}:${strict(password)}@${host}:${port}/`;
}
