const $ = id => document.getElementById(id);
const ask = message => chrome.runtime.sendMessage(message);
let tab;

const PROBLEMS = {
  app_closed: "Open the Password Vault app on this computer.",
  locked: "Your vault is locked. Unlock it in the app."
};

function show(section, note = "") {
  $("pair").hidden = section !== "pair";
  $("vault").hidden = section !== "vault";
  $("note").textContent = note;
}

async function load() {
  const logins = await ask({ type: "logins", page: tab.url });
  if (logins.error === "not_paired") return show("pair");
  if (logins.error) return show("", PROBLEMS[logins.error] || "Something went wrong. Try again.");

  show("vault");
  $("entries").replaceChildren(...logins.map(entry));
  if (!logins.length) $("entries").textContent = "No saved logins for this site yet.";
}

function entry(login) {
  const row = document.createElement("div");
  row.className = "entry";
  const name = document.createElement("div");
  name.className = "entry-user";
  name.textContent = login.username;

  const fill = document.createElement("button");
  fill.textContent = "Fill";
  fill.onclick = async () => {
    await chrome.tabs.sendMessage(tab.id, { type: "fill_from_popup", id: login.id }).catch(() => {});
    window.close();
  };
  const copy = document.createElement("button");
  copy.className = "ghost";
  copy.textContent = "Copy";
  copy.onclick = async () => {
    const result = await ask({ type: "fill", id: login.id, page: tab.url });
    if (result.error) return load();
    await navigator.clipboard.writeText(result.password);
    copy.textContent = "Copied";
  };
  row.append(name, fill, copy);
  return row;
}

$("pairForm").onsubmit = async event => {
  event.preventDefault();
  const status = await ask({ type: "pair", code: $("pairCode").value.trim() });
  $("pairCode").value = "";
  if (status.error === "not_paired") $("pairStatus").textContent = "That code didn't work. Get a new one in the app.";
  else if (status.error) $("pairStatus").textContent = PROBLEMS[status.error] || "Something went wrong. Try again.";
  else load();
};

$("generate").onclick = () => { $("password").value = generatePassword(); };

$("saveForm").onsubmit = async event => {
  event.preventDefault();
  const result = await ask({
    type: "save", page: tab.url, username: $("username").value.trim(), password: $("password").value
  });
  if (result.error) {
    $("saveStatus").textContent = PROBLEMS[result.error] || "Couldn't save. This only works on secure (https) pages.";
    return;
  }
  $("saveForm").reset();
  $("saveStatus").textContent = "Saved.";
  load();
};

(async () => {
  [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  try { $("site").textContent = new URL(tab.url).hostname; } catch { $("site").textContent = ""; }
  load();
})();
