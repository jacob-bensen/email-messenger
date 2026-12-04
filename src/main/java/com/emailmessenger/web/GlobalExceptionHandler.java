package com.emailmessenger.web;

import com.emailmessenger.billing.BillingException;
import com.emailmessenger.billing.PlanLimitExceededException;
import com.emailmessenger.billing.UpgradeModal;
import com.emailmessenger.email.EmailImportException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.FlashMap;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.support.RequestContextUtils;
import org.springframework.web.servlet.view.json.MappingJackson2JsonView;

import java.util.Map;
import java.util.NoSuchElementException;

@ControllerAdvice
class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(NoSuchElementException.class)
    String resourceMissing(Model model, HttpServletResponse response) {
        response.setStatus(HttpStatus.NOT_FOUND.value());
        model.addAttribute("status", 404);
        model.addAttribute("message", "The requested item was not found.");
        return "error";
    }

    @ExceptionHandler({MailException.class, EmailImportException.class})
    String mailError(Exception ex, HttpServletRequest request, Model model, HttpServletResponse response) {
        log.warn("Mail operation failed for {}: {}", request.getRequestURI(), ex.getMessage());
        response.setStatus(HttpStatus.BAD_GATEWAY.value());
        model.addAttribute("status", 502);
        model.addAttribute("message",
                "Could not connect to the mail server. Please check your mailbox settings and try again.");
        return "error";
    }

    @ExceptionHandler(BillingException.class)
    String billingError(BillingException ex, HttpServletRequest request,
                        Model model, HttpServletResponse response) {
        log.warn("Billing operation failed for {}: {}", request.getRequestURI(), ex.getMessage());
        response.setStatus(HttpStatus.BAD_GATEWAY.value());
        model.addAttribute("status", 502);
        model.addAttribute("message",
                "We couldn't reach our payment provider. Please try again in a moment.");
        return "error";
    }

    @ExceptionHandler(PlanLimitExceededException.class)
    String planLimit(PlanLimitExceededException ex, HttpServletRequest request) {
        log.info("Plan limit hit for {} ({} {}/{})", request.getRequestURI(),
                ex.getKind(), ex.getCurrent(), ex.getLimit());
        FlashMap flash = RequestContextUtils.getOutputFlashMap(request);
        flash.put("upgradeModal", UpgradeModal.fromException(ex));
        return "redirect:/threads";
    }

    /**
     * The multipart parse fails before a handler is chosen, so the scoped API
     * advice never sees it; {@code /api} callers still get the JSON envelope
     * (docs/API.md §5.8.2).
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ModelAndView attachmentTooLarge(HttpServletRequest request, Model model, HttpServletResponse response) {
        log.info("Attachment upload too large for {}", request.getRequestURI());
        if (request.getRequestURI().startsWith(request.getContextPath() + "/api/")) {
            MappingJackson2JsonView json = new MappingJackson2JsonView();
            json.setExtractValueFromSingleKeyModel(false);
            ModelAndView error = new ModelAndView(json, "error", Map.of(
                    "code", "attachments_too_large",
                    "message", "Those attachments are too large to send. "
                            + "Keep each file under 10 MB and the total under 25 MB."));
            error.setStatus(HttpStatus.PAYLOAD_TOO_LARGE);
            return error;
        }
        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        model.addAttribute("status", 413);
        model.addAttribute("message",
                "Those attachments are too large to send. Keep the total under 25 MB and try again.");
        return new ModelAndView("error");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    String badArgument(IllegalArgumentException ex, HttpServletRequest request,
                       Model model, HttpServletResponse response) {
        log.warn("Bad request for {}: {}", request.getRequestURI(), ex.getMessage());
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        model.addAttribute("status", 400);
        model.addAttribute("message", "That request looked malformed. Please try again.");
        return "error";
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    String dataConflict(DataIntegrityViolationException ex, HttpServletRequest request,
                        Model model, HttpServletResponse response) {
        log.warn("Data integrity violation for {}: {}", request.getRequestURI(), ex.getMessage());
        response.setStatus(HttpStatus.CONFLICT.value());
        model.addAttribute("status", 409);
        model.addAttribute("message", "A conflict occurred while saving your data. Please try again.");
        return "error";
    }

    @ExceptionHandler(Exception.class)
    String serverError(Exception ex, HttpServletRequest request,
                       Model model, HttpServletResponse response) {
        log.error("Unhandled exception for {}", request.getRequestURI(), ex);
        response.setStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());
        model.addAttribute("status", 500);
        model.addAttribute("message", "Something went wrong on our end. Please try again in a moment.");
        return "error";
    }
}
