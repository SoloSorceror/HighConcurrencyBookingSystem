package com.ticketbooking.notification.service;

import com.ticketbooking.notification.dto.BookingEventPayload;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailNotificationService {

    private static final String FROM_ADDRESS = "no-reply@ticketbooking.local";

    private final JavaMailSender mailSender;

    public void sendBookingEmail(BookingEventPayload event) {
        if (event.userEmail() == null || event.userEmail().isBlank()) {
            log.warn("Skipping email for eventId={} because userEmail is blank", event.eventId());
            return;
        }

        String subject = buildSubject(event);
        String html = buildHtmlBody(event);

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, false, StandardCharsets.UTF_8.name());
            helper.setFrom(FROM_ADDRESS);
            helper.setTo(event.userEmail());
            helper.setSubject(subject);
            helper.setText(html, true);
            mailSender.send(mimeMessage);
            log.info("Sent {} email to {} for bookingCode={} (eventId={})",
                    event.eventType(), event.userEmail(), event.bookingCode(), event.eventId());
        } catch (MessagingException | MailException ex) {
            throw new IllegalStateException("Failed to send SMTP email for eventId=" + event.eventId(), ex);
        }
    }

    private String buildSubject(BookingEventPayload event) {
        return switch (event.eventType()) {
            case "BOOKING_CONFIRMED" -> "Ticket Confirmed: " + event.bookingCode();
            case "BOOKING_CANCELLED" -> "Booking Cancelled & Refunded: " + event.bookingCode();
            case "BOOKING_REFUNDED" -> "Automatic Refund Issued: " + event.bookingCode();
            default -> "Booking Update: " + event.bookingCode();
        };
    }

    private String buildHtmlBody(BookingEventPayload event) {
        BigDecimal displayAmount = event.totalAmount() != null ? event.totalAmount() : event.amount();
        return switch (event.eventType()) {
            case "BOOKING_CONFIRMED" -> """
                    <html><body>
                      <h2>Your tickets are confirmed!</h2>
                      <p><strong>Booking Code:</strong> %s</p>
                      <p><strong>Show ID:</strong> %s</p>
                      <p><strong>Seats:</strong> %s</p>
                      <p><strong>Amount Paid:</strong> %s</p>
                      <p><strong>Payment Reference:</strong> %s</p>
                    </body></html>
                    """.formatted(
                    safe(event.bookingCode()), safe(event.showId()),
                    safe(event.seatCount()), safe(displayAmount), safe(event.gatewayRef()));
            case "BOOKING_CANCELLED" -> """
                    <html><body>
                      <h2>Your booking has been cancelled</h2>
                      <p><strong>Booking Code:</strong> %s</p>
                      <p><strong>Amount Refunded:</strong> %s</p>
                      <p><strong>Refund Reference:</strong> %s</p>
                    </body></html>
                    """.formatted(safe(event.bookingCode()), safe(displayAmount), safe(event.refundRef()));
            case "BOOKING_REFUNDED" -> """
                    <html><body>
                      <h2>Automatic refund issued</h2>
                      <p>Your hold expired or seats became unavailable while payment was completing, so no ticket was booked.</p>
                      <p><strong>Booking Code:</strong> %s</p>
                      <p><strong>Amount Refunded:</strong> %s</p>
                      <p><strong>Refund Reference:</strong> %s</p>
                    </body></html>
                    """.formatted(safe(event.bookingCode()), safe(displayAmount), safe(event.refundRef()));
            default -> """
                    <html><body>
                      <h2>Booking Update (%s)</h2>
                      <p><strong>Booking Code:</strong> %s</p>
                    </body></html>
                    """.formatted(safe(event.eventType()), safe(event.bookingCode()));
        };
    }

    private String safe(Object value) {
        return value == null ? "-" : value.toString();
    }
}
