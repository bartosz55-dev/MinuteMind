"use strict";

const byId = id => document.getElementById(id);
const form = byId("setup");
const code = byId("code");
const key = byId("key");
const model = byId("model");
const favoritesField = byId("favorites");
const results = byId("results");
const search = byId("search");
const onlyFavorites = byId("only-favorites");
const status = byId("catalog-status");
const loadButton = byId("load-models");
const apply = byId("apply");

let models = [];
let currentModel = "";
let favorites = new Set();

function render() {
  const query = search.value.trim().toLocaleLowerCase();
  const matches = models.filter(item => (!onlyFavorites.checked || favorites.has(item.id))
    && (item.name.toLocaleLowerCase().includes(query) || item.id.toLocaleLowerCase().includes(query)));
  matches.sort((a, b) => Number(favorites.has(b.id)) - Number(favorites.has(a.id))
    || a.name.localeCompare(b.name) || a.id.localeCompare(b.id));
  byId("count").textContent = matches.length ? `Wyniki: ${matches.length}` : "Brak pasujących modeli";
  results.replaceChildren();
  for (const item of matches) {
    const row = document.createElement("li");
    const choose = document.createElement("button");
    choose.type = "button";
    choose.className = "model";
    choose.textContent = item.name;
    choose.setAttribute("aria-label", `Wybierz jako model główny: ${item.name}`);
    const detail = document.createElement("small");
    const modelStatus = item.id === model.value ? " · wybrany" : item.id === currentModel ? " · aktualny" : "";
    detail.textContent = item.id + modelStatus;
    choose.append(detail);
    choose.onclick = () => {
      model.value = item.id;
      model.setCustomValidity("");
      render();
      status.textContent = `Wybrano model główny: ${item.name}`;
    };

    const star = document.createElement("button");
    star.type = "button";
    star.className = "star secondary";
    const favorite = favorites.has(item.id);
    star.textContent = favorite ? "★" : "☆";
    star.setAttribute("aria-label", `Ulubiony: ${item.name}`);
    star.setAttribute("aria-pressed", String(favorite));
    star.onclick = () => {
      if (favorites.has(item.id)) {
        favorites.delete(item.id);
      } else if (favorites.size < 40) {
        favorites.add(item.id);
      } else {
        status.textContent = "Możesz zapisać maksymalnie 40 ulubionych modeli.";
        return;
      }
      favoritesField.disabled = false;
      favoritesField.value = Array.from(favorites).join("\n");
      status.textContent = favorites.has(item.id) ? "Dodano do ulubionych." : "Usunięto z ulubionych.";
      render();
    };
    row.append(choose, star);
    results.append(row);
  }
}

loadButton.onclick = async () => {
  if (!code.reportValidity() || !key.reportValidity()) return;
  const body = new URLSearchParams({code: code.value, key: key.value});
  loadButton.disabled = true;
  status.textContent = "Pobieram listę z zegarka…";
  try {
    const response = await fetch("/models", {method: "POST", body});
    if (response.status === 403) {
      status.textContent = "Sprawdź kod z zegarka. Jeśli sesja wygasła, otwórz nową stronę.";
      return;
    }
    if (!response.ok) throw new Error();
    const data = await response.json();
    if (favoritesField.disabled) favorites = new Set(data.favorites);
    currentModel = data.selected;
    models = data.models;
    for (const id of favorites) {
      if (!models.some(item => item.id === id)) models.push({id, name: id});
    }
    byId("catalog").hidden = false;
    status.textContent = data.loaded ? data.provider
      : `${data.provider} · Lista może być niepełna. Sprawdź połączenie i klucz API.`;
    render();
  } catch {
    status.textContent = "Nie udało się pobrać modeli. Możesz wpisać ID ręcznie.";
  } finally {
    loadButton.disabled = false;
  }
};

search.oninput = render;
onlyFavorites.onchange = render;
model.oninput = () => model.setCustomValidity("");
form.onsubmit = event => {
  const id = model.value.trim();
  if (id && !/^[a-zA-Z0-9][a-zA-Z0-9_./:+@~-]{0,199}$/.test(id)) {
    model.setCustomValidity("Sprawdź ID modelu.");
  } else if (apply.checked && !id) {
    model.setCustomValidity("Wybierz lub wpisz model główny.");
  } else if (!key.value.trim() && !id && favoritesField.disabled) {
    status.textContent = "Wpisz klucz, wybierz model lub zmień ulubione.";
    event.preventDefault();
    return;
  }
  if (!model.reportValidity()) {
    event.preventDefault();
    return;
  }
  model.value = id;
};
