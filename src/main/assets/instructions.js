"use strict";

const byId = id => document.getElementById(id);
const pairing = byId("pairing");
const code = byId("code");
const editor = byId("editor");
const agents = byId("agents");
const skills = byId("skills");
const status = byId("status");
const maxFileLength = 16000;
const maxFiles = 12;
const maxTotalLength = 48000;

async function request(fields) {
  const response = await fetch("/instructions", {
    method: "POST",
    body: new URLSearchParams({code: code.value, ...fields})
  });
  if (response.status === 403) throw new Error("Sprawdź kod lub otwórz nową stronę z zegarka.");
  if (!response.ok) throw new Error("Nie udało się zapisać lub odczytać instrukcji.");
  return response;
}

function addSkill(skill = {name: "", markdown: "", favorite: false}) {
  if (skills.childElementCount >= maxFiles) throw new Error("Możesz dodać do 12 skilli.");

  const row = document.createElement("fieldset");
  row.innerHTML = `
    <label>Nazwa <input class="name" maxlength="80" required></label>
    <label>Treść Markdown <textarea class="markdown" maxlength="16000" rows="5" required></textarea></label>
    <label class="check"><input class="favorite" type="checkbox"> Ulubiony · używaj automatycznie</label>
    <button type="button" class="secondary">Usuń skill</button>`;
  row.querySelector(".name").value = skill.name;
  row.querySelector(".markdown").value = skill.markdown;
  row.querySelector(".favorite").checked = skill.favorite;
  row.querySelector("button").onclick = () => {
    row.remove();
    status.textContent = "Skill zostanie usunięty po zapisaniu.";
  };
  skills.append(row);
  return row;
}

pairing.onsubmit = async event => {
  event.preventDefault();
  byId("unlock").disabled = true;
  try {
    const profile = await (await request({})).json();
    agents.value = profile.agents;
    skills.replaceChildren();
    profile.skills.forEach(addSkill);
    pairing.hidden = true;
    editor.hidden = false;
    status.textContent = "";
  } catch (error) {
    status.textContent = error.message;
  } finally {
    byId("unlock").disabled = false;
  }
};

async function readFile(file) {
  if (!/\.(md|markdown)$/i.test(file.name)) throw new Error("Wybierz plik Markdown (.md).");
  if (file.size > maxFileLength * 4) throw new Error("Plik przekracza limit rozmiaru.");
  const markdown = await file.text();
  if (markdown.length > maxFileLength) throw new Error("Plik ma ponad 16 000 znaków.");
  return markdown;
}

byId("agents-file").onchange = async event => {
  const input = event.target;
  if (!input.files.length) return;
  try {
    agents.value = await readFile(input.files[0]);
    status.textContent = "Instrukcje są gotowe do zapisania.";
  } catch (error) {
    status.textContent = error.message;
  } finally {
    input.value = "";
  }
};

byId("skill-files").onchange = async event => {
  const input = event.target;
  try {
    for (const file of input.files) {
      const markdown = await readFile(file);
      if (!markdown.trim()) throw new Error("Plik skilla jest pusty.");
      const frontMatterName = /^---\r?\n[\s\S]*?^name:\s*([^\r\n]+)[\s\S]*?^---\s*$/m.exec(markdown)?.[1];
      const name = frontMatterName?.trim() || file.name.replace(/\.(md|markdown)$/i, "");
      addSkill({name: name.slice(0, 80), markdown, favorite: false});
    }
    status.textContent = "Wybierz ulubione skille i zapisz.";
  } catch (error) {
    status.textContent = error.message;
  } finally {
    input.value = "";
  }
};

byId("add-skill").onclick = () => {
  try {
    addSkill().querySelector(".name").focus();
  } catch (error) {
    status.textContent = error.message;
  }
};

editor.onsubmit = async event => {
  event.preventDefault();
  const profile = {
    agents: agents.value,
    skills: Array.from(skills.children, row => ({
      name: row.querySelector(".name").value.trim(),
      markdown: row.querySelector(".markdown").value,
      favorite: row.querySelector(".favorite").checked
    }))
  };
  if (profile.skills.some(skill => !skill.name || !skill.markdown.trim())) {
    status.textContent = "Uzupełnij nazwę i treść każdego skilla.";
    return;
  }
  const length = profile.agents.length + profile.skills.reduce((size, skill) => size + skill.markdown.length, 0);
  if (length > maxTotalLength) {
    status.textContent = "Łączny limit to 48 000 znaków.";
    return;
  }
  byId("save").disabled = true;
  try {
    await request({profile: JSON.stringify(profile)});
    status.textContent = "Zapisano. Instrukcje będą używane od następnego pytania.";
  } catch (error) {
    status.textContent = error.message;
  } finally {
    byId("save").disabled = false;
  }
};
