@import edu.jefferson.spine.web.ValidationHelper

@param ValidationHelper validation

@if(validation.hasErrors())
    <div role="alert" class="rounded bg-light-error-container/50 border border-light-error/30 px-2.5 py-1.5" data-pt-rating-error>
        @if(validation.hasError("reliefOutcome"))
            <p class="font-label text-label-sm text-light-on-error-container">${validation.getError("reliefOutcome")}</p>
        @endif
        @if(validation.hasError("reliefPercent"))
            <p class="font-label text-label-sm text-light-on-error-container">${validation.getError("reliefPercent")}</p>
        @endif
    </div>
@endif
