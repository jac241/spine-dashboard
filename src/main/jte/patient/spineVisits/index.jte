@import edu.jefferson.spine.outpatient.OutpatientDashboardView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String displayName
@param OutpatientDashboardView dashboard = null
@param boolean loadError = false
@param boolean demoPhaseSwitcherEnabled = false

@template.layout.patient(
    title = page.i18n().lookup("patient.home.title"),
    page = page,
    demoPhaseSwitcherEnabled = demoPhaseSwitcherEnabled,
    content = @`
        @template.patient.components.statusBanner(
            page = page,
            displayName = displayName,
            statusBanner = dashboard != null ? dashboard.statusBanner() : null,
            loading = false,
            oob = false
        )

        <div id="spine-visits" class="flex flex-col gap-3">
            @template.patient.spineVisits.list(
                page = page,
                dashboard = dashboard,
                loadError = loadError
            )
        </div>

        @template.patient.components.comingSoonCards(page = page)
    `
)
