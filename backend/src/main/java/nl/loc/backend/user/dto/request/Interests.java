package nl.loc.backend.user.dto.request;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.Optional;
import nl.loc.backend.event.model.EventTag;

/** Null or empty, or 5 to 8 different event tag slugs. */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = Interests.Validator.class)
public @interface Interests {

    String message() default "Pick 5 to 8 different interests from the event tags, or none";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<Interests, List<String>> {
        @Override
        public boolean isValid(List<String> slugs, ConstraintValidatorContext context) {
            if (slugs == null || slugs.isEmpty()) {
                return true;
            }
            List<Optional<EventTag>> tags = slugs.stream().map(EventTag::fromSlug).toList();
            return slugs.size() >= 5 && slugs.size() <= 8
                    && tags.stream().allMatch(Optional::isPresent)
                    && tags.stream().distinct().count() == tags.size();
        }
    }
}
