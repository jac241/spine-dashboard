@import edu.jefferson.spine.web.PageContext

@param PageContext page

<!-- Muted Coming Soon Roadmap Cards (zero fake clinical data) -->
<section class="flex flex-col gap-3" aria-label="Upcoming Features" data-coming-soon-section>
    <article class="bg-light-surface-container-low border border-light-outline-variant rounded-md p-4 flex flex-col gap-1.5 opacity-80" data-coming-soon-card="physical-therapy">
        <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2">
                <span class="material-symbols-outlined text-light-on-surface-variant text-title-md" aria-hidden="true">physical_therapy</span>
                <h2 class="font-headline text-title-md text-light-on-surface-variant">${page.i18n().lookup("patient.outpatient.pt.title")}</h2>
            </div>
            <span class="inline-flex items-center px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.outpatient.soon.badge")}</span>
        </div>
        <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.outpatient.pt.body")}</p>
    </article>

    <article class="bg-light-surface-container-low border border-light-outline-variant rounded-md p-4 flex flex-col gap-1.5 opacity-80" data-coming-soon-card="pain-management">
        <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2">
                <span class="material-symbols-outlined text-light-on-surface-variant text-title-md" aria-hidden="true">vaccines</span>
                <h2 class="font-headline text-title-md text-light-on-surface-variant">${page.i18n().lookup("patient.outpatient.pain.title")}</h2>
            </div>
            <span class="inline-flex items-center px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.outpatient.soon.badge")}</span>
        </div>
        <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.outpatient.pain.body")}</p>
    </article>

    <article class="bg-light-surface-container-low border border-light-outline-variant rounded-md p-4 flex flex-col gap-1.5 opacity-80" data-coming-soon-card="symptom-mapper">
        <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2">
                <span class="material-symbols-outlined text-light-on-surface-variant text-title-md" aria-hidden="true">accessibility_new</span>
                <h2 class="font-headline text-title-md text-light-on-surface-variant">${page.i18n().lookup("patient.outpatient.symptoms.title")}</h2>
            </div>
            <span class="inline-flex items-center px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.outpatient.soon.badge")}</span>
        </div>
        <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.outpatient.symptoms.body")}</p>
    </article>
</section>
