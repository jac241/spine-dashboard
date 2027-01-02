// Interactive outside Pain Management visit and procedure behaviors kept in an external script
// for strict CSP. Uses document-level event delegation so behaviors remain intact across HTMX swaps.

const PAIN_DURATION_MAX_BY_UNIT = {
  DAYS: "365",
  WEEKS: "104",
  MONTHS: "120",
};

const PAIN_SPINAL_LEVEL_OPTIONS = [
  "C2\u2013C3",
  "C3\u2013C4",
  "C4\u2013C5",
  "C5\u2013C6",
  "C6\u2013C7",
  "C7\u2013T1",
  "T1\u2013T2",
  "T2\u2013T3",
  "T3\u2013T4",
  "T4\u2013T5",
  "T5\u2013T6",
  "T6\u2013T7",
  "T7\u2013T8",
  "T8\u2013T9",
  "T9\u2013T10",
  "T10\u2013T11",
  "T11\u2013T12",
  "T12\u2013L1",
  "L1\u2013L2",
  "L2\u2013L3",
  "L3\u2013L4",
  "L4\u2013L5",
  "L5\u2013S1",
  "L3",
  "L4",
  "L5",
  "S1",
  "Lower back",
  "Neck",
  "Mid-back",
];

const pendingAutofilledByFormId = new Map();

function setPainFormContainerExpanded(containerId, toggleSelector, firstInputId, expanded) {
  const container = document.getElementById(containerId);
  if (!container) {
    return;
  }
  container.classList.toggle("hidden", !expanded);
  for (const toggle of document.querySelectorAll(toggleSelector)) {
    toggle.setAttribute("aria-expanded", expanded ? "true" : "false");
  }
  if (expanded) {
    syncAllPainProcedureForms(container);
    const firstInput =
      document.getElementById(firstInputId) ||
      container.querySelector("select, input");
    if (firstInput instanceof HTMLElement) {
      firstInput.focus();
    }
  } else {
    closeAllPainClinicDropdowns(null);
    closeAllPainSpinalDropdowns(null);
  }
}

function hydratePainClinicDropdownFromStore(dropdown, storeId) {
  if (dropdown.querySelector("[data-pain-clinic-option]")) {
    return;
  }
  const store = document.getElementById(storeId);
  if (!store) {
    return;
  }
  const clone = store.cloneNode(true);
  clone.removeAttribute("id");
  clone.classList.remove("hidden");
  while (clone.firstChild) {
    dropdown.appendChild(clone.firstChild);
  }
}

function filterPainClinicDropdown(input) {
  const wrapper = input.closest("[data-pain-clinic-wrapper]");
  if (!wrapper) {
    return;
  }
  const dropdown = wrapper.querySelector("[data-pain-clinic-dropdown]");
  if (!dropdown) {
    return;
  }
  const storeId =
    wrapper.getAttribute("data-pain-clinic-store-id") ||
    "pain-clinic-suggestions-store";
  hydratePainClinicDropdownFromStore(dropdown, storeId);

  const options = dropdown.querySelectorAll("[data-pain-clinic-option]");
  if (options.length === 0) {
    dropdown.classList.add("hidden");
    input.setAttribute("aria-expanded", "false");
    return;
  }

  const query = (input.value || "").trim().toLowerCase();
  let visibleCount = 0;
  for (const option of options) {
    const clinic = (option.getAttribute("data-clinic") || "").toLowerCase();
    const subtitle = (option.getAttribute("data-subtitle") || "").toLowerCase();
    const specialist = (option.getAttribute("data-specialist") || "").toLowerCase();
    const match =
      query === "" ||
      clinic.includes(query) ||
      subtitle.includes(query) ||
      specialist.includes(query);
    option.classList.toggle("hidden", !match);
    if (match) {
      visibleCount += 1;
    }
  }

  const shouldShow = visibleCount > 0;
  dropdown.classList.toggle("hidden", !shouldShow);
  input.setAttribute("aria-expanded", shouldShow ? "true" : "false");
}

function closePainClinicDropdown(wrapper) {
  const dropdown = wrapper.querySelector("[data-pain-clinic-dropdown]");
  if (dropdown) {
    dropdown.classList.add("hidden");
  }
  const input = wrapper.querySelector("[data-pain-clinic-input]");
  if (input) {
    input.setAttribute("aria-expanded", "false");
  }
}

function closeAllPainClinicDropdowns(exceptWrapper) {
  for (const dropdown of document.querySelectorAll("[data-pain-clinic-dropdown]")) {
    const wrapper = dropdown.closest("[data-pain-clinic-wrapper]");
    if (exceptWrapper && wrapper === exceptWrapper) {
      continue;
    }
    if (wrapper) {
      closePainClinicDropdown(wrapper);
    }
  }
}

function selectPainClinicOption(option) {
  const wrapper = option.closest("[data-pain-clinic-wrapper]");
  const clinicInput = wrapper?.querySelector("[data-pain-clinic-input]");
  const form = option.closest("form");
  const specialistInput = form?.querySelector("[data-pain-specialist-input]");

  if (clinicInput instanceof HTMLInputElement) {
    clinicInput.value = option.getAttribute("data-clinic") || "";
  }

  const specialist = (option.getAttribute("data-specialist") || "").trim();
  if (specialistInput instanceof HTMLInputElement) {
    const isEmpty = specialistInput.value.trim() === "";
    const wasAutofilled =
      specialistInput.dataset.autofilledValue !== undefined &&
      specialistInput.value === specialistInput.dataset.autofilledValue;

    if (isEmpty || wasAutofilled) {
      if (specialist !== "") {
        specialistInput.value = specialist;
        specialistInput.dataset.autofilledValue = specialist;
      } else if (wasAutofilled) {
        specialistInput.value = "";
        delete specialistInput.dataset.autofilledValue;
      }
    }
  }

  closeAllPainClinicDropdowns(null);
  if (clinicInput instanceof HTMLInputElement) {
    clinicInput.focus();
  }
}

function canonicalSpinalToken(raw) {
  return raw
    .trim()
    .replace(/[-\u2013\u2014]/g, "-")
    .replace(/\s+/g, " ")
    .toLowerCase();
}

function splitSpinalTokens(rawValue) {
  return (rawValue || "")
    .split(",")
    .map((part) => part.trim())
    .filter((part) => part.length > 0);
}

function dedupeSpinalTokens(tokens) {
  const seen = new Set();
  const deduped = [];
  for (const token of tokens) {
    const trimmed = token.trim();
    if (trimmed.length === 0) {
      continue;
    }
    const key = canonicalSpinalToken(trimmed);
    if (!seen.has(key)) {
      seen.add(key);
      deduped.push(trimmed);
    }
  }
  return deduped;
}

function syncPainSpinalChips(wrapper) {
  const input = wrapper.querySelector("[data-pain-spinal-input]");
  if (!(input instanceof HTMLInputElement)) {
    return;
  }
  const activeKeys = new Set(splitSpinalTokens(input.value).map(canonicalSpinalToken));
  for (const chip of wrapper.querySelectorAll("[data-pain-spinal-chip]")) {
    const chipValue = chip.getAttribute("data-spinal-value") || "";
    const active = activeKeys.has(canonicalSpinalToken(chipValue));
    chip.setAttribute("aria-pressed", active ? "true" : "false");
    chip.classList.toggle("bg-light-secondary", active);
    chip.classList.toggle("text-light-on-secondary", active);
    chip.classList.toggle("border-light-secondary", active);
    chip.classList.toggle("bg-light-surface-container-low", !active);
    chip.classList.toggle("text-light-on-surface", !active);
    chip.classList.toggle("border-light-outline-variant", !active);
  }
}

function closePainSpinalDropdown(wrapper) {
  const dropdown = wrapper.querySelector("[data-pain-spinal-dropdown]");
  if (dropdown) {
    dropdown.classList.add("hidden");
  }
  const input = wrapper.querySelector("[data-pain-spinal-input]");
  if (input) {
    input.setAttribute("aria-expanded", "false");
  }
}

function closeAllPainSpinalDropdowns(exceptWrapper) {
  for (const dropdown of document.querySelectorAll("[data-pain-spinal-dropdown]")) {
    const wrapper = dropdown.closest("[data-pain-spinal-wrapper]");
    if (exceptWrapper && wrapper === exceptWrapper) {
      continue;
    }
    if (wrapper) {
      closePainSpinalDropdown(wrapper);
    }
  }
}

function renderPainSpinalDropdown(input) {
  const wrapper = input.closest("[data-pain-spinal-wrapper]");
  if (!wrapper) {
    return;
  }
  const dropdown = wrapper.querySelector("[data-pain-spinal-dropdown]");
  if (!dropdown) {
    return;
  }

  const parts = (input.value || "").split(",");
  const activeToken = parts[parts.length - 1] || "";
  const query = canonicalSpinalToken(activeToken);
  const existingKeys = new Set(
    parts
      .slice(0, -1)
      .map(canonicalSpinalToken)
      .filter((key) => key.length > 0),
  );

  const matches = PAIN_SPINAL_LEVEL_OPTIONS.filter((option) => {
    const key = canonicalSpinalToken(option);
    if (existingKeys.has(key)) {
      return false;
    }
    return query === "" || key.includes(query);
  });

  dropdown.textContent = "";
  if (matches.length === 0) {
    dropdown.classList.add("hidden");
    input.setAttribute("aria-expanded", "false");
    return;
  }

  for (const match of matches) {
    const button = document.createElement("button");
    button.type = "button";
    button.setAttribute("role", "option");
    button.setAttribute("data-pain-spinal-option", "");
    button.setAttribute("data-spinal-value", match);
    button.className =
      "w-full text-left px-3 py-2 hover:bg-light-surface-container-low font-body text-body-md text-light-on-surface";
    button.textContent = match;
    dropdown.appendChild(button);
  }

  dropdown.classList.remove("hidden");
  input.setAttribute("aria-expanded", "true");
}

function selectPainSpinalOption(option) {
  const wrapper = option.closest("[data-pain-spinal-wrapper]");
  const input = wrapper?.querySelector("[data-pain-spinal-input]");
  if (!(input instanceof HTMLInputElement)) {
    return;
  }
  const selectedValue = option.getAttribute("data-spinal-value") || "";
  const parts = (input.value || "").split(",");
  const priorTokens = dedupeSpinalTokens(parts.slice(0, -1));
  const seen = new Set(priorTokens.map(canonicalSpinalToken));
  if (selectedValue && !seen.has(canonicalSpinalToken(selectedValue))) {
    priorTokens.push(selectedValue);
  }
  input.value = priorTokens.length > 0 ? `${priorTokens.join(", ")}, ` : "";
  syncPainSpinalChips(wrapper);
  closePainSpinalDropdown(wrapper);
  input.focus();
}

function togglePainSpinalChip(chip) {
  const wrapper = chip.closest("[data-pain-spinal-wrapper]");
  const input = wrapper?.querySelector("[data-pain-spinal-input]");
  if (!(input instanceof HTMLInputElement)) {
    return;
  }
  const targetValue = chip.getAttribute("data-spinal-value") || "";
  const targetKey = canonicalSpinalToken(targetValue);
  const tokens = dedupeSpinalTokens(splitSpinalTokens(input.value));
  const hasToken = tokens.some((token) => canonicalSpinalToken(token) === targetKey);
  const nextTokens = hasToken
    ? tokens.filter((token) => canonicalSpinalToken(token) !== targetKey)
    : [...tokens, targetValue];
  input.value = nextTokens.join(", ");
  syncPainSpinalChips(wrapper);
  closePainSpinalDropdown(wrapper);
}

function syncPainDurationState(form) {
  const fieldset = form.querySelector("[data-pain-duration-fieldset]");
  if (!(fieldset instanceof HTMLFieldSetElement)) {
    return;
  }
  const selectedRelief = form.querySelector("input[name='reliefLevel']:checked");
  const isNoRelief = selectedRelief instanceof HTMLInputElement && selectedRelief.value === "NO_RELIEF";
  const valueInput = form.querySelector("[data-pain-duration-value]");
  const unitSelect = form.querySelector("[data-pain-duration-unit]");

  if (isNoRelief) {
    fieldset.disabled = true;
    const notSureRadio = form.querySelector("input[name='reliefDurationMode'][value='NOT_SURE']");
    if (notSureRadio instanceof HTMLInputElement) {
      notSureRadio.checked = true;
    }
    if (valueInput instanceof HTMLInputElement) {
      valueInput.value = "";
      valueInput.disabled = true;
    }
    if (unitSelect instanceof HTMLSelectElement) {
      unitSelect.value = "";
      unitSelect.disabled = true;
    }
    return;
  }

  fieldset.disabled = false;
  const selectedMode = form.querySelector("input[name='reliefDurationMode']:checked");
  const isWoreOff = selectedMode instanceof HTMLInputElement && selectedMode.value === "WORE_OFF";
  if (valueInput instanceof HTMLInputElement) {
    valueInput.disabled = !isWoreOff;
    if (!isWoreOff) {
      valueInput.value = "";
    }
  }
  if (unitSelect instanceof HTMLSelectElement) {
    unitSelect.disabled = !isWoreOff;
    if (!isWoreOff) {
      unitSelect.value = "";
    }
    if (valueInput instanceof HTMLInputElement) {
      valueInput.max = PAIN_DURATION_MAX_BY_UNIT[unitSelect.value] || "365";
    }
  }
}

function syncAllPainProcedureForms(root) {
  const scope = root instanceof Element || root instanceof Document ? root : document;
  for (const form of scope.querySelectorAll("[data-pain-procedure-form-el]")) {
    syncPainDurationState(form);
  }
  for (const wrapper of scope.querySelectorAll("[data-pain-spinal-wrapper]")) {
    syncPainSpinalChips(wrapper);
  }
}

document.addEventListener("DOMContentLoaded", () => {
  syncAllPainProcedureForms(document);
});

document.addEventListener("htmx:beforeSwap", (event) => {
  const status = event.detail?.xhr?.status;
  const target = event.detail?.target;
  if (status !== 422 || !(target instanceof Element) || !target.id) {
    return;
  }
  const specialistInput = target.querySelector("[data-pain-specialist-input]");
  if (
    specialistInput instanceof HTMLInputElement &&
    specialistInput.dataset.autofilledValue !== undefined &&
    specialistInput.value === specialistInput.dataset.autofilledValue
  ) {
    pendingAutofilledByFormId.set(target.id, specialistInput.dataset.autofilledValue);
  } else {
    pendingAutofilledByFormId.delete(target.id);
  }
});

document.addEventListener("htmx:afterSwap", (event) => {
  const status = event.detail?.xhr?.status;
  const swapped = event.detail?.elt;
  if (status === 200 && swapped instanceof Element) {
    for (const formId of Array.from(pendingAutofilledByFormId.keys())) {
      const formEl = document.getElementById(formId);
      if (formEl && swapped.contains(formEl) && !formEl.querySelector("[data-pain-error]")) {
        pendingAutofilledByFormId.delete(formId);
      }
    }
  }
  for (const [formId, savedValue] of Array.from(pendingAutofilledByFormId.entries())) {
    const formEl = document.getElementById(formId);
    if (!formEl) {
      pendingAutofilledByFormId.delete(formId);
      continue;
    }
    const specialistInput = formEl.querySelector("[data-pain-specialist-input]");
    if (specialistInput instanceof HTMLInputElement && specialistInput.value === savedValue) {
      specialistInput.dataset.autofilledValue = savedValue;
    }
    pendingAutofilledByFormId.delete(formId);
  }
  syncAllPainProcedureForms(swapped || document);
});

document.addEventListener("click", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }

  const option = target.closest("[data-pain-clinic-option]");
  if (option) {
    selectPainClinicOption(option);
    return;
  }

  const spinalOption = target.closest("[data-pain-spinal-option]");
  if (spinalOption) {
    selectPainSpinalOption(spinalOption);
    return;
  }

  const spinalChip = target.closest("[data-pain-spinal-chip]");
  if (spinalChip) {
    togglePainSpinalChip(spinalChip);
    return;
  }

  const visitToggle = target.closest("[data-pain-visit-toggle]");
  if (visitToggle) {
    const container = document.getElementById("new-pain-visit-container");
    const isHidden = container ? container.classList.contains("hidden") : true;
    setPainFormContainerExpanded("new-pain-visit-container", "[data-pain-visit-toggle]", "new-pain-visit-date", isHidden);
    return;
  }

  const cancelVisitCreate = target.closest("[data-pain-visit-cancel]");
  if (cancelVisitCreate) {
    setPainFormContainerExpanded("new-pain-visit-container", "[data-pain-visit-toggle]", "new-pain-visit-date", false);
    return;
  }

  const procedureToggle = target.closest("[data-pain-procedure-toggle]");
  if (procedureToggle) {
    const container = document.getElementById("new-pain-procedure-container");
    const isHidden = container ? container.classList.contains("hidden") : true;
    setPainFormContainerExpanded(
      "new-pain-procedure-container",
      "[data-pain-procedure-toggle]",
      "new-pain-procedure-type",
      isHidden,
    );
    return;
  }

  const cancelProcedureCreate = target.closest("[data-pain-procedure-cancel]");
  if (cancelProcedureCreate) {
    setPainFormContainerExpanded(
      "new-pain-procedure-container",
      "[data-pain-procedure-toggle]",
      "new-pain-procedure-type",
      false,
    );
    return;
  }

  const deleteTrigger = target.closest("[data-pain-delete-trigger]");
  if (deleteTrigger) {
    const container = deleteTrigger.closest("[data-pain-delete-container]");
    const confirmGroup = container?.querySelector("[data-pain-delete-confirm-group]");
    if (confirmGroup) {
      deleteTrigger.classList.add("hidden");
      confirmGroup.classList.remove("hidden");
    }
    return;
  }

  const deleteCancel = target.closest("[data-pain-delete-cancel]");
  if (deleteCancel) {
    const container = deleteCancel.closest("[data-pain-delete-container]");
    const trigger = container?.querySelector("[data-pain-delete-trigger]");
    const confirmGroup = container?.querySelector("[data-pain-delete-confirm-group]");
    if (trigger && confirmGroup) {
      confirmGroup.classList.add("hidden");
      trigger.classList.remove("hidden");
    }
    return;
  }

  const clinicWrapper = target.closest("[data-pain-clinic-wrapper]");
  closeAllPainClinicDropdowns(clinicWrapper);
  const spinalWrapper = target.closest("[data-pain-spinal-wrapper]");
  closeAllPainSpinalDropdowns(spinalWrapper);
});

document.addEventListener("focusin", (event) => {
  const target = event.target;
  if (!(target instanceof HTMLInputElement)) {
    return;
  }
  if (target.matches("[data-pain-clinic-input]")) {
    filterPainClinicDropdown(target);
    return;
  }
  if (target.matches("[data-pain-spinal-input]")) {
    renderPainSpinalDropdown(target);
  }
});

document.addEventListener("focusout", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }
  const clinicWrapper = target.closest("[data-pain-clinic-wrapper]");
  if (
    clinicWrapper &&
    (!(event.relatedTarget instanceof Node) || !clinicWrapper.contains(event.relatedTarget))
  ) {
    closePainClinicDropdown(clinicWrapper);
  }
  const spinalWrapper = target.closest("[data-pain-spinal-wrapper]");
  if (
    spinalWrapper &&
    (!(event.relatedTarget instanceof Node) || !spinalWrapper.contains(event.relatedTarget))
  ) {
    closePainSpinalDropdown(spinalWrapper);
  }
});

document.addEventListener("input", (event) => {
  const target = event.target;
  if (!(target instanceof HTMLInputElement)) {
    return;
  }
  if (target.matches("[data-pain-clinic-input]")) {
    filterPainClinicDropdown(target);
    return;
  }
  if (target.matches("[data-pain-spinal-input]")) {
    const wrapper = target.closest("[data-pain-spinal-wrapper]");
    if (wrapper) {
      syncPainSpinalChips(wrapper);
    }
    renderPainSpinalDropdown(target);
    return;
  }
  if (target.matches("[data-pain-specialist-input]")) {
    delete target.dataset.autofilledValue;
  }
});

document.addEventListener("change", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }
  if (
    target.matches(
      "[data-pain-relief-radio], [data-pain-duration-mode], [data-pain-duration-unit]",
    )
  ) {
    const form = target.closest("form");
    if (form) {
      syncPainDurationState(form);
    }
  }
});

document.addEventListener("mousedown", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }
  if (target.closest("[data-pain-clinic-option], [data-pain-spinal-option]")) {
    // Prevent premature blur/focusout before the button's click event fires.
    event.preventDefault();
  }
});

document.addEventListener("keydown", (event) => {
  const target = event.target;
  if (event.key === "Escape") {
    closeAllPainClinicDropdowns(null);
    closeAllPainSpinalDropdowns(null);
    return;
  }
  if (
    (event.key === "Enter" || event.key === " ") &&
    target instanceof Element
  ) {
    const clinicOption = target.closest("[data-pain-clinic-option]");
    if (clinicOption) {
      event.preventDefault();
      selectPainClinicOption(clinicOption);
      return;
    }
    const spinalOption = target.closest("[data-pain-spinal-option]");
    if (spinalOption) {
      event.preventDefault();
      selectPainSpinalOption(spinalOption);
    }
  }
});
