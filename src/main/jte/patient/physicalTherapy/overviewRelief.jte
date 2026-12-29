@import edu.jefferson.spine.web.presenter.PhysicalTherapyReliefSummaryView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param PhysicalTherapyReliefSummaryView relief = null
@param boolean oob = false

@if(relief == null)
    @if(oob)
        <div id="pt-overview-relief" hx-swap-oob="outerHTML" class="hidden" data-pt-overview-relief></div>
    @else
        <div id="pt-overview-relief" class="hidden" data-pt-overview-relief></div>
    @endif
@else
    !{String toneClasses = "positive".equals(relief.tone()) ? "bg-light-success-container text-light-on-success-container" : ("negative".equals(relief.tone()) ? "bg-light-error-container text-light-on-error-container" : "bg-light-surface-container text-light-on-surface-variant");}
    @if(oob)
        <div id="pt-overview-relief" hx-swap-oob="outerHTML" class="flex items-center justify-between gap-2 px-2.5 py-1.5 rounded ${toneClasses}" data-pt-overview-relief>
            <span class="font-label text-label-sm">${page.i18n().lookup("patient.pt.relief.latest_label")}</span>
            <span class="font-label text-label-md tabular-nums" data-pt-overview-relief-value>${relief.headlineText()}</span>
        </div>
    @else
        <div id="pt-overview-relief" class="flex items-center justify-between gap-2 px-2.5 py-1.5 rounded ${toneClasses}" data-pt-overview-relief>
            <span class="font-label text-label-sm">${page.i18n().lookup("patient.pt.relief.latest_label")}</span>
            <span class="font-label text-label-md tabular-nums" data-pt-overview-relief-value>${relief.headlineText()}</span>
        </div>
    @endif
@endif
