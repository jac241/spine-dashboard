// Interactive outside Pain Management visit behaviors kept in an external script for strict CSP.
// Uses document-level event delegation so behaviors remain intact across HTMX swaps.

function setCreateFormExpanded(expanded) {
  const container = document.getElementById("new-pain-visit-container");
  if (!container) {
    return;
  }
  container.classList.toggle("hidden", !expanded);
  for (const toggle of document.querySelectorAll("[data-pain-visit-toggle]")) {
    toggle.setAttribute("aria-expanded", expanded ? "true" : "false");
  }
  if (expanded) {
    const firstInput =
      document.getElementById("new-pain-visit-date") ||
      container.querySelector("input");
    if (firstInput instanceof HTMLElement) {
      firstInput.focus();
    }
  } else {
    closeAllPainClinicDropdowns(null);
  }
}

function hydratePainClinicDropdownFromStore(dropdown) {
  if (dropdown.querySelector("[data-pain-clinic-option]")) {
    return;
  }
  const store = document.getElementById("pain-clinic-suggestions-store");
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
  hydratePainClinicDropdownFromStore(dropdown);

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
  const form = option.closest("form") || document.getElementById("new-pain-visit-form");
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

  const toggle = target.closest("[data-pain-visit-toggle]");
  if (toggle) {
    const container = document.getElementById("new-pain-visit-container");
    const isHidden = container ? container.classList.contains("hidden") : true;
    setCreateFormExpanded(isHidden);
    return;
  }

  const cancelCreate = target.closest("[data-pain-visit-cancel]");
  if (cancelCreate) {
    setCreateFormExpanded(false);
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

  const wrapper = target.closest("[data-pain-clinic-wrapper]");
  closeAllPainClinicDropdowns(wrapper);
});

document.addEventListener("focusin", (event) => {
  const target = event.target;
  if (target instanceof HTMLInputElement && target.matches("[data-pain-clinic-input]")) {
    filterPainClinicDropdown(target);
  }
});

document.addEventListener("focusout", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }
  const wrapper = target.closest("[data-pain-clinic-wrapper]");
  if (!wrapper) {
    return;
  }
  if (!(event.relatedTarget instanceof Node) || !wrapper.contains(event.relatedTarget)) {
    closePainClinicDropdown(wrapper);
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
  if (target.matches("[data-pain-specialist-input]")) {
    delete target.dataset.autofilledValue;
  }
});

document.addEventListener("mousedown", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }
  if (target.closest("[data-pain-clinic-option]")) {
    // Prevent premature blur/focusout before the button's click event fires.
    event.preventDefault();
  }
});

document.addEventListener("keydown", (event) => {
  if (event.key === "Escape") {
    closeAllPainClinicDropdowns(null);
  }
});
