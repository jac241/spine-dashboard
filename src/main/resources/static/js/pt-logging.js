// Interactive Physical Therapy logging behaviors kept in an external script for strict CSP.
// Uses document-level event delegation so behaviors remain intact across HTMX swaps.

const ACTIVE_OUTCOME_CLASSES = [
  "bg-light-secondary",
  "text-light-on-secondary",
  "border-light-secondary",
];
const INACTIVE_OUTCOME_CLASSES = [
  "bg-light-surface",
  "text-light-on-surface-variant",
  "border-light-outline-variant",
];

function formatReliefReadout(outcome, percent) {
  if (outcome === "IMPROVED") {
    return `${percent}% better`;
  }
  if (outcome === "NO_CHANGE") {
    return "0% change";
  }
  if (outcome === "WORSE") {
    return "Worse";
  }
  return "Not yet rated";
}

function hydrateDropdownFromStore(dropdown) {
  if (dropdown.querySelector("[data-pt-location-option]")) {
    return;
  }
  const store = document.getElementById("pt-location-suggestions-store");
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

function syncDirtyState(group) {
  if (!group.matches("[data-pt-rating-form]")) {
    return;
  }
  const actionsRow = group.querySelector("[data-pt-relief-actions]");
  const saveButton = group.querySelector("[data-pt-save-relief]");
  const outcomeInput = group.querySelector("[data-pt-outcome-input]");
  const percentInput = group.querySelector("[data-pt-percent-input]");
  if (!saveButton || !outcomeInput || !percentInput) {
    return;
  }

  const initialOutcome = group.getAttribute("data-initial-outcome") || "";
  const initialPercent = group.getAttribute("data-initial-percent") || "";
  const currentOutcome = outcomeInput.value || "";
  const currentPercent = percentInput.value || "";

  const isDirty =
    currentOutcome !== "" &&
    (currentOutcome !== initialOutcome || currentPercent !== initialPercent);

  saveButton.disabled = !isDirty;
  if (actionsRow) {
    actionsRow.classList.toggle("hidden", !isDirty);
  }
}

function resetReliefRating(group) {
  const initialOutcome = group.getAttribute("data-initial-outcome") || "";
  const initialPercent = group.getAttribute("data-initial-percent") || "";
  const outcomeInput = group.querySelector("[data-pt-outcome-input]");
  const percentInput = group.querySelector("[data-pt-percent-input]");
  const slider = group.querySelector("[data-pt-relief-slider]");
  const readout = group.querySelector("[data-pt-relief-readout]");

  if (!outcomeInput || !percentInput || !slider) {
    return;
  }

  if (initialOutcome === "") {
    outcomeInput.value = "";
    percentInput.value = "";
    for (const btn of group.querySelectorAll("[data-pt-outcome-btn]")) {
      btn.setAttribute("aria-pressed", "false");
      for (const cls of ACTIVE_OUTCOME_CLASSES) {
        btn.classList.remove(cls);
      }
      for (const cls of INACTIVE_OUTCOME_CLASSES) {
        btn.classList.add(cls);
      }
    }
    slider.min = "0";
    slider.value = "0";
    slider.disabled = true;
    slider.setAttribute("aria-disabled", "true");
    if (readout) {
      readout.textContent = formatReliefReadout("", "");
    }
  } else {
    percentInput.value = initialPercent;
    slider.value = initialPercent;
    applyOutcomeSelection(group, initialOutcome);
    if (initialOutcome === "IMPROVED") {
      percentInput.value = initialPercent;
      slider.value = initialPercent;
      if (readout) {
        readout.textContent = formatReliefReadout(initialOutcome, initialPercent);
      }
    }
  }

  const errorBox = group.querySelector('[id$="-rating-error"]');
  if (errorBox) {
    errorBox.innerHTML = "";
  }
  syncDirtyState(group);
}

function applyOutcomeSelection(group, outcome) {
  const outcomeInput = group.querySelector("[data-pt-outcome-input]");
  const percentInput = group.querySelector("[data-pt-percent-input]");
  const slider = group.querySelector("[data-pt-relief-slider]");
  const readout = group.querySelector("[data-pt-relief-readout]");

  if (!outcomeInput || !percentInput || !slider) {
    return;
  }

  outcomeInput.value = outcome;
  for (const btn of group.querySelectorAll("[data-pt-outcome-btn]")) {
    const selected = btn.getAttribute("data-outcome") === outcome;
    btn.setAttribute("aria-pressed", selected ? "true" : "false");
    for (const cls of ACTIVE_OUTCOME_CLASSES) {
      btn.classList.toggle(cls, selected);
    }
    for (const cls of INACTIVE_OUTCOME_CLASSES) {
      btn.classList.toggle(cls, !selected);
    }
  }

  if (outcome === "IMPROVED") {
    slider.min = "5";
    slider.max = "100";
    slider.step = "5";
    slider.disabled = false;
    slider.setAttribute("aria-disabled", "false");
    let numeric = parseInt(percentInput.value || slider.value || "0", 10);
    if (Number.isNaN(numeric) || numeric < 5 || numeric > 100 || numeric % 5 !== 0) {
      numeric = 5;
    }
    slider.value = String(numeric);
    percentInput.value = String(numeric);
    if (readout) {
      readout.textContent = formatReliefReadout(outcome, numeric);
    }
  } else {
    slider.min = "0";
    slider.value = "0";
    slider.disabled = true;
    slider.setAttribute("aria-disabled", "true");
    percentInput.value = "0";
    if (readout) {
      readout.textContent = formatReliefReadout(outcome, 0);
    }
  }

  syncDirtyState(group);
}

function filterLocationDropdown(input) {
  const wrapper = input.closest("[data-pt-location-wrapper]");
  if (!wrapper) {
    return;
  }
  const dropdown = wrapper.querySelector("[data-pt-location-dropdown]");
  if (!dropdown) {
    return;
  }
  hydrateDropdownFromStore(dropdown);

  const options = dropdown.querySelectorAll("[data-pt-location-option]");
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
    const match = query === "" || clinic.includes(query) || subtitle.includes(query);
    option.classList.toggle("hidden", !match);
    if (match) {
      visibleCount += 1;
    }
  }

  const shouldShow = visibleCount > 0;
  dropdown.classList.toggle("hidden", !shouldShow);
  input.setAttribute("aria-expanded", shouldShow ? "true" : "false");
}

function closeLocationDropdown(wrapper) {
  const dropdown = wrapper.querySelector("[data-pt-location-dropdown]");
  if (dropdown) {
    dropdown.classList.add("hidden");
  }
  const input = wrapper.querySelector("[data-pt-location-input]");
  if (input) {
    input.setAttribute("aria-expanded", "false");
  }
}

function closeAllLocationDropdowns(exceptWrapper) {
  for (const dropdown of document.querySelectorAll("[data-pt-location-dropdown]")) {
    const wrapper = dropdown.closest("[data-pt-location-wrapper]");
    if (exceptWrapper && wrapper === exceptWrapper) {
      continue;
    }
    if (wrapper) {
      closeLocationDropdown(wrapper);
    }
  }
}

function selectPtLocationOption(option) {
  const wrapper = option.closest("[data-pt-location-wrapper]");
  const clinicInput = wrapper?.querySelector("[data-pt-location-input]");
  const form = option.closest("form") || document.getElementById("new-pt-form");
  const therapistInput = form?.querySelector("[data-pt-therapist-input]");

  if (clinicInput instanceof HTMLInputElement) {
    clinicInput.value = option.getAttribute("data-clinic") || "";
  }

  const therapist = (option.getAttribute("data-therapist") || "").trim();
  if (therapistInput instanceof HTMLInputElement) {
    const isEmpty = therapistInput.value.trim() === "";
    const wasAutofilled =
      therapistInput.dataset.autofilledValue !== undefined &&
      therapistInput.value === therapistInput.dataset.autofilledValue;

    if (isEmpty || wasAutofilled) {
      if (therapist !== "") {
        therapistInput.value = therapist;
        therapistInput.dataset.autofilledValue = therapist;
      } else if (wasAutofilled) {
        therapistInput.value = "";
        delete therapistInput.dataset.autofilledValue;
      }
    }
  }

  closeAllLocationDropdowns(null);
  if (clinicInput instanceof HTMLInputElement) {
    clinicInput.focus();
  }
}

document.addEventListener("click", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }

  const option = target.closest("[data-pt-location-option]");
  if (option) {
    selectPtLocationOption(option);
    return;
  }

  const logCta = target.closest("[data-pt-log-cta]");
  if (logCta) {
    const form = document.getElementById("new-pt-form");
    const modality = document.getElementById("new-pt-type");
    if (form) {
      const reducedMotion =
        window.matchMedia &&
        window.matchMedia("(prefers-reduced-motion: reduce)").matches;
      form.scrollIntoView({
        behavior: reducedMotion ? "auto" : "smooth",
        block: "start",
      });
    }
    if (modality instanceof HTMLElement) {
      modality.focus();
    }
    return;
  }

  const outcomeBtn = target.closest("[data-pt-outcome-btn]");
  if (outcomeBtn) {
    const group = outcomeBtn.closest("[data-pt-relief-group]");
    const outcome = outcomeBtn.getAttribute("data-outcome");
    if (group && outcome) {
      applyOutcomeSelection(group, outcome);
    }
    return;
  }

  const cancelReliefBtn = target.closest("[data-pt-cancel-relief]");
  if (cancelReliefBtn) {
    const group = cancelReliefBtn.closest("[data-pt-rating-form]");
    if (group) {
      resetReliefRating(group);
    }
    return;
  }

  const deleteTrigger = target.closest("[data-pt-delete-trigger]");
  if (deleteTrigger) {
    const container = deleteTrigger.closest("[data-pt-delete-container]");
    const confirmGroup = container?.querySelector("[data-pt-delete-confirm-group]");
    if (confirmGroup) {
      deleteTrigger.classList.add("hidden");
      confirmGroup.classList.remove("hidden");
    }
    return;
  }

  const deleteCancel = target.closest("[data-pt-delete-cancel]");
  if (deleteCancel) {
    const container = deleteCancel.closest("[data-pt-delete-container]");
    const trigger = container?.querySelector("[data-pt-delete-trigger]");
    const confirmGroup = container?.querySelector("[data-pt-delete-confirm-group]");
    if (trigger && confirmGroup) {
      confirmGroup.classList.add("hidden");
      trigger.classList.remove("hidden");
    }
    return;
  }

  const wrapper = target.closest("[data-pt-location-wrapper]");
  closeAllLocationDropdowns(wrapper);
});

document.addEventListener("focusin", (event) => {
  const target = event.target;
  if (target instanceof HTMLInputElement && target.matches("[data-pt-location-input]")) {
    filterLocationDropdown(target);
  }
});

document.addEventListener("focusout", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }
  const wrapper = target.closest("[data-pt-location-wrapper]");
  if (!wrapper) {
    return;
  }
  if (!(event.relatedTarget instanceof Node) || !wrapper.contains(event.relatedTarget)) {
    closeLocationDropdown(wrapper);
  }
});

document.addEventListener("input", (event) => {
  const target = event.target;
  if (!(target instanceof HTMLInputElement)) {
    return;
  }

  if (target.matches("[data-pt-location-input]")) {
    filterLocationDropdown(target);
    return;
  }

  if (target.matches("[data-pt-therapist-input]")) {
    delete target.dataset.autofilledValue;
    return;
  }

  if (target.matches("[data-pt-relief-slider]")) {
    const group = target.closest("[data-pt-relief-group]");
    if (!group) {
      return;
    }
    const percentInput = group.querySelector("[data-pt-percent-input]");
    const outcomeInput = group.querySelector("[data-pt-outcome-input]");
    const readout = group.querySelector("[data-pt-relief-readout]");
    const val = target.value;
    if (percentInput) {
      percentInput.value = val;
    }
    if (readout && outcomeInput) {
      readout.textContent = formatReliefReadout(outcomeInput.value, val);
    }
    syncDirtyState(group);
  }
});

document.addEventListener("mousedown", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }
  if (target.closest("[data-pt-location-option]")) {
    // Prevent premature blur/focusout before the button's click event fires.
    event.preventDefault();
  }
});

document.addEventListener("keydown", (event) => {
  if (event.key === "Escape") {
    closeAllLocationDropdowns(null);
  }
});
