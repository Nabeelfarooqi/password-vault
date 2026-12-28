// Adds fill and generate buttons beside password boxes, and offers to save logins.
// Everything it draws lives in a closed shadow root, and it ignores clicks that a script faked,
// so the page can't press these buttons or read what they show.
const ERRORS = {
  not_paired: "Connect the extension first: click its icon.",
  locked: "Unlock your vault first.",
  app_closed: "Open the Password Vault app first.",
  insecure_page: "This page isn't secure, so nothing was saved."
};

const STYLE = `
  :host { all: initial; }
  * { box-sizing: border-box; font-family: "Segoe UI", Arial, sans-serif; }
  .tools { position: fixed; display: flex; gap: 6px; }
  button { cursor: pointer; border-radius: 6px; border: 1px solid #7aa2f7; background: #24283b;
    color: #c0caf5; font-size: 13px; padding: 5px 8px; }
  button:focus-visible, input:focus-visible { outline: 2px solid #7aa2f7; outline-offset: 2px; }
  .menu { position: fixed; min-width: 180px; padding: 6px; background: #24283b;
    border: 1px solid #2f334d; border-radius: 8px; box-shadow: 0 8px 24px rgba(0,0,0,.4); }
  .menu button { display: block; width: 100%; border: 0; text-align: left; padding: 8px 10px; }
  .menu button:hover { background: #2f334d; }
  .banner { position: fixed; top: 16px; right: 16px; width: 270px; padding: 14px; color: #c0caf5;
    background: #24283b; border: 1px solid #2f334d; border-radius: 10px;
    box-shadow: 0 8px 24px rgba(0,0,0,.5); font-size: 13px; }
  .banner strong { color: #fff; }
  .banner input { width: 100%; margin: 8px 0 10px; padding: 6px 8px; background: #1f2335;
    border: 1px solid #2f334d; border-radius: 6px; color: #c0caf5; }
  .row { display: flex; gap: 8px; }
  .row button { flex: 1; }
  .primary { background: #7aa2f7; color: #1a1b26; font-weight: bold; }
  .status { min-height: 16px; margin-top: 6px; font-size: 12px; }
`;

let host, root, field, tools, menu, banner, timer;
let filledPassword = null;
let lastCapture = 0;

const ask = message => chrome.runtime.sendMessage(message).catch(() => ({ error: "app_closed" }));

function element(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children);
  return node;
}

function button(label, title, onClick, className = "") {
  const node = element("button", { type: "button", textContent: label, title, className });
  node.addEventListener("click", event => {
    event.stopPropagation();
    if (event.isTrusted) onClick();
  });
  return node;
}

function ensureRoot() {
  if (host?.isConnected) return;
  host = element("div");
  host.style.cssText = "position:fixed;top:0;left:0;z-index:2147483647";
  root = host.attachShadow({ mode: "closed" });
  root.append(element("style", { textContent: STYLE }));
  document.documentElement.append(host);
}

function setValue(input, value) {
  // React and similar libraries only notice changes made through the original setter.
  Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set.call(input, value);
  input.dispatchEvent(new Event("input", { bubbles: true }));
  input.dispatchEvent(new Event("change", { bubbles: true }));
}

function usernameFieldFor(passwordField) {
  const scope = passwordField.closest("form") || document;
  const inputs = [...scope.querySelectorAll('input[type="text"], input[type="email"], input:not([type])')];
  const named = inputs.find(input => /user|email|login/i.test(
    `${input.name} ${input.id} ${input.autocomplete} ${input.placeholder}`));
  return named || inputs[0] || null;
}

function place() {
  if (!tools || !field) return;
  const box = field.getBoundingClientRect();
  tools.hidden = !field.isConnected || box.width === 0;
  tools.style.top = `${box.top + box.height / 2 - 14}px`;
  tools.style.left = `${Math.min(box.right + 6, innerWidth - 90)}px`;
}

function closeMenu() {
  menu?.remove();
  menu = null;
}

function openMenu(logins) {
  if (menu) return closeMenu();
  menu = element("div", { className: "menu" });
  for (const login of logins) {
    menu.append(button(login.username, `Fill the login for ${login.site}`, async () => {
      closeMenu();
      const result = await ask({ type: "fill", id: login.id });
      if (result.error) return showBanner(ERRORS[result.error] || "Couldn't fill this login.");
      const username = usernameFieldFor(field);
      if (username) setValue(username, result.username);
      setValue(field, result.password);
      filledPassword = result.password;
    }));
  }
  const box = field.getBoundingClientRect();
  menu.style.top = `${box.bottom + 6}px`;
  menu.style.left = `${Math.max(8, Math.min(box.left, innerWidth - 200))}px`;
  root.append(menu);
}

function showBanner(message) {
  ensureRoot();
  banner?.remove();
  const current = element("div", { className: "banner", role: "status" }, message);
  banner = current;
  root.append(current);
  setTimeout(() => current.remove(), 4000);
}

function offerToSave(password, username) {
  ensureRoot();
  banner?.remove();
  const name = element("input", { value: username, placeholder: "Username", ariaLabel: "Username" });
  const status = element("div", { className: "status", role: "status" });
  const current = element("div", { className: "banner" },
    element("strong", { textContent: `Save this login for ${location.hostname}?` }), name,
    element("div", { className: "row" },
      button("Save", "Save to your vault", async () => {
        const result = await ask({ type: "save", username: name.value.trim(), password });
        if (result.error) {
          status.textContent = ERRORS[result.error] || "Enter a username first.";
          return;
        }
        filledPassword = password;
        status.textContent = "Saved.";
        setTimeout(() => current.remove(), 1000);
      }, "primary"),
      button("Not now", "Close", () => current.remove())),
    status);
  banner = current;
  root.append(current);
}

function capture() {
  if (!field || Date.now() - lastCapture < 500) return;
  lastCapture = Date.now();
  const password = field.value;
  const username = usernameFieldFor(field)?.value.trim();
  if (password && username && password !== filledPassword) offerToSave(password, username);
}

async function check() {
  const found = document.querySelector('input[type="password"]');
  if (found === field && tools?.isConnected) return place();
  tools?.remove();
  closeMenu();
  tools = null;
  field = found;
  if (!found) return;

  const logins = await ask({ type: "logins" });
  if (field !== found || logins.error) return; // the page moved on, or the vault is locked or closed

  ensureRoot();
  tools = element("div", { className: "tools" });
  if (logins.length) tools.append(button("\u{1F511}", "Fill a saved login", () => openMenu(logins)));
  tools.append(button("\u2728", "Generate a strong password", () => {
    const password = generatePassword();
    setValue(field, password);
    offerToSave(password, usernameFieldFor(field)?.value.trim() || "");
  }));
  root.append(tools);
  place();

  if (!found.dataset.vaultWatched) {
    found.dataset.vaultWatched = "true";
    found.closest("form")?.addEventListener("submit", capture, true);
    found.addEventListener("keydown", event => event.key === "Enter" && capture());
  }
}

// Fill requests from the popup go through the same background check, so no password is in the message.
chrome.runtime.onMessage.addListener(async message => {
  if (message.type !== "fill_from_popup" || !field) return;
  const result = await ask({ type: "fill", id: message.id });
  if (result.error) return;
  const username = usernameFieldFor(field);
  if (username) setValue(username, result.username);
  setValue(field, result.password);
  filledPassword = result.password;
});

function schedule() {
  clearTimeout(timer);
  timer = setTimeout(check, 300);
}

check();
new MutationObserver(schedule).observe(document.documentElement, { childList: true, subtree: true });
addEventListener("scroll", place, true);
addEventListener("resize", place);
addEventListener("focus", () => { if (!tools) { field = null; schedule(); } });
document.addEventListener("click", event => { if (event.target !== host) closeMenu(); });
