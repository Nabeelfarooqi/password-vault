// The only part of the extension that talks to the desktop app or holds the pairing code.
// Content scripts run next to untrusted pages, so they get usernames, and one password at a time
// after the user picks it.
const API = "http://127.0.0.1:17431";

// By default content scripts can read extension storage too. This keeps the pairing code away from them.
chrome.storage.local.setAccessLevel({ accessLevel: "TRUSTED_CONTEXTS" });

async function call(path, form) {
  const { pairingCode } = await chrome.storage.local.get("pairingCode");
  if (!pairingCode) return { error: "not_paired" };
  try {
    const response = await fetch(API + path, {
      method: form ? "POST" : "GET",
      headers: { Authorization: `Bearer ${pairingCode}` },
      body: form && new URLSearchParams(form)
    });
    return await response.json();
  } catch {
    return { error: "app_closed" };
  }
}

async function handle(message, sender) {
  // Chrome fills in sender.url, so a web page can't pass itself off as the popup or as another site.
  const fromPopup = sender.url?.startsWith(chrome.runtime.getURL(""));

  if (fromPopup && message.type === "pair") {
    await chrome.storage.local.set({ pairingCode: message.code });
    const status = await call("/status");
    if (status.error === "not_paired") await chrome.storage.local.remove("pairingCode");
    return status;
  }

  const page = fromPopup ? message.page : sender.url;
  switch (message.type) {
    case "status": return call("/status");
    case "logins": return call("/logins", { page });
    case "fill": return call("/fill", { page, id: message.id });
    case "save": return call("/save", { page, username: message.username, password: message.password });
    default: return { error: "unknown_request" };
  }
}

chrome.runtime.onMessage.addListener((message, sender, reply) => {
  if (sender.id !== chrome.runtime.id) return false;
  handle(message, sender).then(reply, () => reply({ error: "failed" }));
  return true;
});
