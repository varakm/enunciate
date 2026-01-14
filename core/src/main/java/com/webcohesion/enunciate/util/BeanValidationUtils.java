/**
 * Copyright © 2006-2016 Web Cohesion (info@webcohesion.com)
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.webcohesion.enunciate.util;

import com.webcohesion.enunciate.javac.decorations.Annotations;
import com.webcohesion.enunciate.javac.decorations.DecoratedProcessingEnvironment;
import com.webcohesion.enunciate.javac.decorations.element.DecoratedTypeElement;
import com.webcohesion.enunciate.javac.decorations.type.DecoratedDeclaredType;
import com.webcohesion.enunciate.javac.decorations.type.DecoratedTypeMirror;
import com.webcohesion.enunciate.metadata.AllowedValues;
import com.webcohesion.enunciate.metadata.ReadOnly;

import javax.annotation.ParametersAreNonnullByDefault;
import javax.lang.model.element.*;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeMirror;
import java.lang.annotation.Annotation;
import java.text.MessageFormat;
import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Ryan Heaton
 */
public class BeanValidationUtils {

  private static final Set<String> OPTIONALS;

  private BeanValidationUtils() {
  }

  static {
    HashSet<String> opts = new HashSet<>();
    opts.add(Optional.class.getName());
    opts.add(OptionalInt.class.getName());
    opts.add(OptionalLong.class.getName());
    opts.add(OptionalDouble.class.getName());
    OPTIONALS = Collections.unmodifiableSet(opts);
  }

    public static boolean isNotNull(Element el) {
        return isNotNull(el, true);
    }

    public static boolean isNotNull(Element el, String ... ignoredValidationGroups) {
        return isNotNull(el, true, ignoredValidationGroups);
    }

  private static boolean isNotNull(Element el, boolean recurse, String ... ignoredValidationGroups) {
    final TypeMirror asType = el.asType();
    if (asType instanceof PrimitiveType) {
      return true;
    }
    if (asType instanceof DeclaredType &&
       OPTIONALS.stream().anyMatch(p ->
          ((QualifiedNameable) ((DeclaredType) asType).asElement()).getQualifiedName().contentEquals(p))) {
      return false;
    }
    if (getActiveValidation(el, javax.validation.constraints.NotNull.class, ignoredValidationGroups) != null
        || getActiveValidation(el, jakarta.validation.constraints.NotNull.class, ignoredValidationGroups) != null
            || getActiveValidation(el, javax.annotation.Nonnull.class, ignoredValidationGroups) != null  // no replacement in jakarta
            || getActiveValidation(el, javax.validation.constraints.NotEmpty.class, ignoredValidationGroups) != null
            || getActiveValidation(el, jakarta.validation.constraints.NotEmpty.class, ignoredValidationGroups) != null
            || getActiveValidation(el, javax.validation.constraints.NotBlank.class, ignoredValidationGroups) != null
            || getActiveValidation(el, jakarta.validation.constraints.NotBlank.class, ignoredValidationGroups) != null) {
      return true;
    }
    if (el.getAnnotation(javax.annotation.Nullable.class) != null) {
      return false;
    }
    List<? extends AnnotationMirror> annotations = el.getAnnotationMirrors();
    for (AnnotationMirror annotation : annotations) {
      DeclaredType annotationType = annotation.getAnnotationType();
      if (annotationType != null) {
        Element annotationElement = annotationType.asElement();
        try {
          if (getActiveValidation(annotationElement, javax.validation.constraints.NotNull.class, ignoredValidationGroups) != null
            || getActiveValidation(annotationElement, jakarta.validation.constraints.NotNull.class, ignoredValidationGroups) != null) {
            return true;
          }
          if (recurse && isNotNull(annotationElement, false, ignoredValidationGroups)) {
            return true;
          }
        }
        catch (Exception e) {
          //See https://github.com/stoicflame/enunciate/issues/872; recursing sometimes encounters types not on the classpath.
          return false;
        }
      }
    }

    return notNullByDefault(el);
  }

    private static <A extends Annotation> A getActiveValidation(Element el, Class<A> annotationClass, String ... ignoredValidationGroups) {
        String annotationClassName = annotationClass.getName();
        for (AnnotationMirror annotationMirror : el.getAnnotationMirrors()) {
            if (annotationMirror.getAnnotationType().toString().equals(annotationClassName)) {
                return isActiveValidationAnnotation(annotationMirror, ignoredValidationGroups) ? el.getAnnotation(annotationClass) : null;
            }
        }
        return null;
    }

    private static boolean isActiveValidationAnnotation(AnnotationMirror annotationMirror, String ... ignoredValidationGroups) {
        List<String> ignored = Arrays.asList(ignoredValidationGroups);
        for (String validationGroup : getValidationGroups(annotationMirror)) {
            if (ignored.contains(validationGroup)) {
                return false;
            }
        }
        return true;
    }

//    private static List<String> getValidationGroups(AnnotationMirror annotationMirror) {
//        for (ExecutableElement value : annotationMirror.getElementValues().keySet()) {
//            if (value.getSimpleName().toString().equals("groups")) {
//                AnnotationValue annotationValue = annotationMirror.getElementValues().get(value);
//                List<Attribute.Class> groupAttributes = (List<Attribute.Class>) annotationValue.getValue();
//                List<String> groups = new ArrayList(groupAttributes.size());
//                for (Attribute.Class groupAttribute : groupAttributes) {
//                    groups.add((groupAttribute.getValue().toString()));
//                }
//                return groups;
//            }
//        }
//        return Collections.emptyList();
//    }

    private static List<String> getValidationGroups(AnnotationMirror annotationMirror) {
        // Prejde elementy anotácie a nájde element s názvom "groups"
        for (ExecutableElement value : annotationMirror.getElementValues().keySet()) {
            if (value.getSimpleName().toString().equals("groups")) {
                AnnotationValue annotationValue = annotationMirror.getElementValues().get(value);
                // V JDK 11 je hodnota pre Class<?>[] reprezentovaná ako List<? extends AnnotationValue>
                // (viď oficiálnu špecifikáciu AnnotationValue) [1](https://github-wiki-see.page/m/stoicflame/enunciate/wiki/Enunciate-Specific-Annotations)
                Object raw = annotationValue.getValue();
                if (raw instanceof List) {
                    @SuppressWarnings("unchecked")
                    List<? extends AnnotationValue> values = (List<? extends AnnotationValue>) raw;

                    List<String> groups = new ArrayList<>(values.size());
                    for (AnnotationValue item : values) {
                        // Každá položka drží typ (Class literal) ako TypeMirror.
                        // Získame ho cez visitor (verejné API) a vezmeme FQCN cez toString().
                        // Pozn.: toString() vráti formu vhodnú do zdrojového kódu anotácie. [1](https://github-wiki-see.page/m/stoicflame/enunciate/wiki/Enunciate-Specific-Annotations)

                        javax.lang.model.type.TypeMirror tm =
                                item.accept(new javax.lang.model.util.SimpleAnnotationValueVisitor9<TypeMirror, Void>() {
                                    @Override
                                    public TypeMirror visitType(TypeMirror t, Void p) {
                                        return t;
                                    }
                                    @Override
                                    protected TypeMirror defaultAction(Object o, Void p) {
                                        return null;
                                    }
                                }, null);

                        if (tm != null) {
                            groups.add(tm.toString());
                        } else {
                            // Fallback: ak by nebol TypeMirror dostupný, vezmeme textovú reprezentáciu hodnoty
                            groups.add(String.valueOf(item.getValue()));
                        }
                    }
                    return java.util.Collections.unmodifiableList(groups);
                }
            }
        }
        return java.util.Collections.emptyList();
    }

  private static boolean notNullByDefault(Element el) {
    if (el == null) {
      return false;
    }
    if (el.getAnnotation(ParametersAreNonnullByDefault.class) != null) {
      return true;
    }
    return notNullByDefault(el.getEnclosingElement());
  }

  public static boolean hasConstraints(Element el, boolean required, String ... ignoredValidationGroups) {
    if (required) {
      return true;
    }

    if (el.getAnnotation(ReadOnly.class) != null) {
      return true;
    }

    List<? extends AnnotationMirror> annotations = el.getAnnotationMirrors();
    for (AnnotationMirror annotation : annotations) {
      DeclaredType annotationType = annotation.getAnnotationType();
      if (annotationType != null) {
        Element annotationElement = annotationType.asElement();
        if (annotationElement != null) {
          Element pckg = annotationElement.getEnclosingElement();
          if (pckg instanceof PackageElement) {
            String packageQualifiedName = ((PackageElement) pckg).getQualifiedName().toString();
            boolean nameEqualsJavax = packageQualifiedName.equals("javax.validation.constraints");
            boolean nameEqualsJakarta = packageQualifiedName.equals("jakarta.validation.constraints");
            if (nameEqualsJakarta || nameEqualsJavax) {
              return isActiveValidationAnnotation(annotation, ignoredValidationGroups);
            }
          }
          if (AllowedValues.class.getName().equals(((TypeElement)annotationElement).getQualifiedName().toString())) {
            return true;
          }
        }
      }
    }

    return false;
  }

    public static List<Constraint> collectConstraints(Element el, boolean required, boolean explicitlyNotRequired,  String defaultValue, DecoratedProcessingEnvironment env, String... ignoredValidationGroups) {
        List<Constraint> constraints = new ArrayList<Constraint>();

        javax.validation.constraints.Null mustBeNull = getActiveValidation(el, javax.validation.constraints.Null.class, ignoredValidationGroups);
        jakarta.validation.constraints.Null mustBeNull2 = getActiveValidation(el, jakarta.validation.constraints.Null.class, ignoredValidationGroups);
        if (mustBeNull != null || mustBeNull2 != null) {
            constraints.add(new Constraint(ConstraintType.Null));
            return constraints;
        }

        String type = describeTypeIfPrimitive(el);

        required = required || (isNotNull(el, ignoredValidationGroups) && defaultValue == null);
        if (required && !explicitlyNotRequired) {
            constraints.add(new Constraint(ConstraintType.NotNull));
        }

        javax.validation.constraints.NotNull notNull = getActiveValidation(el, javax.validation.constraints.NotNull.class, ignoredValidationGroups);
        jakarta.validation.constraints.NotNull notNull2 = getActiveValidation(el, jakarta.validation.constraints.NotNull.class, ignoredValidationGroups);
        if (notNull != null || notNull2 != null ) {
            constraints.add(new Constraint(ConstraintType.NotNull));
        }


        ReadOnly readOnly = el.getAnnotation(ReadOnly.class);
        if (readOnly != null) {
            constraints.add(new Constraint(ConstraintType.Readonly, type));
        }

        javax.validation.constraints.AssertFalse mustBeFalse = getActiveValidation(el, javax.validation.constraints.AssertFalse.class, ignoredValidationGroups);
        jakarta.validation.constraints.AssertFalse mustBeFalse2 = getActiveValidation(el, jakarta.validation.constraints.AssertFalse.class, ignoredValidationGroups);
        if (mustBeFalse != null || mustBeFalse2 != null) {
            constraints.add(new Constraint(ConstraintType.False));
        }

        javax.validation.constraints.AssertTrue mustBeTrue = getActiveValidation(el, javax.validation.constraints.AssertTrue.class, ignoredValidationGroups);
        jakarta.validation.constraints.AssertTrue mustBeTrue2 = getActiveValidation(el, jakarta.validation.constraints.AssertTrue.class, ignoredValidationGroups);
        if (mustBeTrue != null || mustBeTrue2 != null) {
            constraints.add(new Constraint(ConstraintType.True));
        }

        javax.validation.constraints.DecimalMax decimalMax = getActiveValidation(el, javax.validation.constraints.DecimalMax.class, ignoredValidationGroups);
        jakarta.validation.constraints.DecimalMax decimalMax2 = getActiveValidation(el, jakarta.validation.constraints.DecimalMax.class, ignoredValidationGroups);
        if (decimalMax != null || decimalMax2 != null) {
            String value = decimalMax != null ? decimalMax.value() : decimalMax2.value();
            boolean inclusive = decimalMax != null ? decimalMax.inclusive() : decimalMax2.inclusive();
            constraints.add(new Constraint(ConstraintType.DecimalMax, value, inclusive));
        }

        javax.validation.constraints.DecimalMin decimalMin = getActiveValidation(el, javax.validation.constraints.DecimalMin.class, ignoredValidationGroups);
        jakarta.validation.constraints.DecimalMin decimalMin2 = getActiveValidation(el, jakarta.validation.constraints.DecimalMin.class, ignoredValidationGroups);
        if (decimalMin != null || decimalMin2 != null) {
            String value = decimalMin != null ? decimalMin.value() : decimalMin2.value();
            boolean inclusive = decimalMin != null ? decimalMin.inclusive() : decimalMin2.inclusive();
            constraints.add(new Constraint(ConstraintType.DecimalMin, value, inclusive));
        }

        javax.validation.constraints.Digits digits = getActiveValidation(el, javax.validation.constraints.Digits.class, ignoredValidationGroups);
        jakarta.validation.constraints.Digits digits2 = getActiveValidation(el, jakarta.validation.constraints.Digits.class, ignoredValidationGroups);
        if (digits != null || digits2 != null) {
            int integer = digits != null ? digits.integer() : digits2.integer();
            int fraction = digits != null ? digits.fraction() : digits2.fraction();
            constraints.add(new Constraint(ConstraintType.Digits, integer, fraction));
        }

        javax.validation.constraints.Future dateInFuture = getActiveValidation(el, javax.validation.constraints.Future.class, ignoredValidationGroups);
        jakarta.validation.constraints.Future dateInFuture2 = getActiveValidation(el, jakarta.validation.constraints.Future.class, ignoredValidationGroups);
        if (dateInFuture != null || dateInFuture2 != null) {
            constraints.add(new Constraint(ConstraintType.Future));
        }

        javax.validation.constraints.Max max = getActiveValidation(el, javax.validation.constraints.Max.class, ignoredValidationGroups);
        jakarta.validation.constraints.Max max2 = getActiveValidation(el, jakarta.validation.constraints.Max.class, ignoredValidationGroups);
        if (max != null || max2 != null) {
            constraints.add(new Constraint(ConstraintType.Max, (max != null ? max.value() : max2.value())));
        }

        javax.validation.constraints.Min min = getActiveValidation(el, javax.validation.constraints.Min.class, ignoredValidationGroups);
        jakarta.validation.constraints.Min min2 = getActiveValidation(el, jakarta.validation.constraints.Min.class, ignoredValidationGroups);
        if (min != null || min2 != null) {
            constraints.add(new Constraint(ConstraintType.Min, (min != null ? min.value() : min2.value())));
        }

        javax.validation.constraints.Past dateInPast = getActiveValidation(el, javax.validation.constraints.Past.class, ignoredValidationGroups);
        jakarta.validation.constraints.Past dateInPast2 = getActiveValidation(el, jakarta.validation.constraints.Past.class, ignoredValidationGroups);
        if (dateInPast != null || dateInPast2 != null) {
            constraints.add(new Constraint(ConstraintType.Past));
        }

        javax.validation.constraints.Pattern mustMatchPattern = getActiveValidation(el, javax.validation.constraints.Pattern.class, ignoredValidationGroups);
        jakarta.validation.constraints.Pattern mustMatchPattern2 = getActiveValidation(el, jakarta.validation.constraints.Pattern.class, ignoredValidationGroups);
        if (mustMatchPattern != null || mustMatchPattern2 != null) {
            constraints.add(new Constraint(ConstraintType.Regexp, (mustMatchPattern != null ? mustMatchPattern.regexp() : mustMatchPattern2.regexp())));
        }

        AllowedValues allowedValues = getActiveValidation(el, AllowedValues.class, ignoredValidationGroups);
        if (allowedValues != null) {
            DecoratedTypeMirror enumMirror = Annotations.mirrorOf(allowedValues::value, env);
            String values = ((DecoratedTypeElement) ((DecoratedDeclaredType) enumMirror).asElement()).enumValues().stream().map(VariableElement::getSimpleName).collect(Collectors.joining(", "));
            constraints.add(new Constraint(ConstraintType.AllowedValues, values));
        }

        javax.validation.constraints.Size size = getActiveValidation(el, javax.validation.constraints.Size.class, ignoredValidationGroups);
        jakarta.validation.constraints.Size size2 = getActiveValidation(el, jakarta.validation.constraints.Size.class, ignoredValidationGroups);
        if (size != null || size2 != null) {
            constraints.add(new Constraint(ConstraintType.Size, size != null ? size.max() : size2.max(), size != null ? size.min() : size2.min()));
        }

        javax.validation.constraints.Email email = getActiveValidation(el, javax.validation.constraints.Email.class, ignoredValidationGroups);
        jakarta.validation.constraints.Email email2 = getActiveValidation(el, jakarta.validation.constraints.Email.class, ignoredValidationGroups);
        if (email != null || email2 != null) {
            constraints.add(new Constraint(ConstraintType.Email));
        }

        javax.validation.constraints.NotEmpty notEmpty = getActiveValidation(el, javax.validation.constraints.NotEmpty.class, ignoredValidationGroups);
        jakarta.validation.constraints.NotEmpty notEmpty2 = getActiveValidation(el, jakarta.validation.constraints.NotEmpty.class, ignoredValidationGroups);
        if (notEmpty != null || notEmpty2 != null) {
            constraints.add(new Constraint(ConstraintType.NotEmpty));
        }

        javax.validation.constraints.NotBlank notBlank = getActiveValidation(el, javax.validation.constraints.NotBlank.class, ignoredValidationGroups);
        jakarta.validation.constraints.NotBlank notBlank2 = getActiveValidation(el, jakarta.validation.constraints.NotBlank.class, ignoredValidationGroups);
        if (notBlank != null || notBlank2 != null) {
            constraints.add(new Constraint(ConstraintType.NotBlank));
        }

        javax.validation.constraints.Positive positive = getActiveValidation(el, javax.validation.constraints.Positive.class, ignoredValidationGroups);
        jakarta.validation.constraints.Positive positive2 = getActiveValidation(el, jakarta.validation.constraints.Positive.class, ignoredValidationGroups);
        if (positive != null || positive2 != null) {
            constraints.add(new Constraint(ConstraintType.Positive, type));
        }

        javax.validation.constraints.PositiveOrZero positiveOrZero = getActiveValidation(el, javax.validation.constraints.PositiveOrZero.class, ignoredValidationGroups);
        jakarta.validation.constraints.PositiveOrZero positiveOrZero2 = getActiveValidation(el, jakarta.validation.constraints.PositiveOrZero.class, ignoredValidationGroups);
        if (positiveOrZero != null || positiveOrZero2 != null) {
            constraints.add(new Constraint(ConstraintType.PositiveOrZero, type));
        }

        javax.validation.constraints.Negative negative = getActiveValidation(el, javax.validation.constraints.Negative.class, ignoredValidationGroups);
        jakarta.validation.constraints.Negative negative2 = getActiveValidation(el, jakarta.validation.constraints.Negative.class, ignoredValidationGroups);
        if (negative != null || negative2 != null) {
            constraints.add(new Constraint(ConstraintType.Negative, type));
        }

        javax.validation.constraints.NegativeOrZero negativeOrZero = getActiveValidation(el, javax.validation.constraints.NegativeOrZero.class, ignoredValidationGroups);
        jakarta.validation.constraints.NegativeOrZero negativeOrZero2 = getActiveValidation(el, jakarta.validation.constraints.NegativeOrZero.class, ignoredValidationGroups);
        if (negativeOrZero != null || negativeOrZero2 != null) {
            constraints.add(new Constraint(ConstraintType.NegativeOrZero, type));
        }

        javax.validation.constraints.PastOrPresent pastOrPresent = getActiveValidation(el, javax.validation.constraints.PastOrPresent.class, ignoredValidationGroups);
        jakarta.validation.constraints.PastOrPresent pastOrPresent2 = getActiveValidation(el, jakarta.validation.constraints.PastOrPresent.class, ignoredValidationGroups);
        if (pastOrPresent != null || pastOrPresent2 != null) {
            constraints.add(new Constraint(ConstraintType.PastOrPresent, type));
        }

        javax.validation.constraints.FutureOrPresent futureOrPresent = getActiveValidation(el, javax.validation.constraints.FutureOrPresent.class, ignoredValidationGroups);
        jakarta.validation.constraints.FutureOrPresent futureOrPresent2 = getActiveValidation(el, jakarta.validation.constraints.FutureOrPresent.class, ignoredValidationGroups);
        if (futureOrPresent != null || futureOrPresent2 != null) {
            constraints.add(new Constraint(ConstraintType.FutureOrPresent, type));
        }

        return constraints;
    }



    public static String describeConstraints(Element el, boolean required, boolean explicitlyNotRequired, String defaultValue, DecoratedProcessingEnvironment env, String ... ignoredValidationGroups) {
//    public static String describeConstraints(Element el, boolean required, String ... ignoredValidationGroups) {
        List<Constraint> constraints = collectConstraints(el, required, explicitlyNotRequired, defaultValue, env, ignoredValidationGroups);

        if (required) {
            addRequiredIfNotPresent(constraints);
        }

        if (constraints.isEmpty()) {
            return null;
        }

        StringBuilder builder = new StringBuilder();
        Iterator<Constraint> it = constraints.iterator();
        while (it.hasNext()) {
            String token = it.next().toString();
            builder.append(token);
            if (it.hasNext()) {
                builder.append(", ");
            }
        }
        return builder.toString();
    }

  private static String describeTypeIfPrimitive(Element el) {
    final TypeMirror type = el.asType();
    if (type instanceof PrimitiveType) {
      return " " + type.getKind().name().toLowerCase();
    }
    else {
      switch (type.toString()) {
        case "java.lang.Integer":
          return " int";
        case "java.lang.Short":
          return " short";
        case "java.lang.Float":
          return " float";
        case "java.lang.Double":
          return " double";
        case "java.lang.Long":
          return " long";
        case "java.lang.Character":
          return " char";
        case "java.lang.Byte":
          return " byte";
        case "java.lang.Boolean":
          return " boolean";
      }
    }
    return "";
  }


    private static void addRequiredIfNotPresent(List<Constraint> constraints) {
        for (Constraint constraint : constraints) {
            if (constraint.getType() == ConstraintType.NotNull) {
                return;
            }
        }

        constraints.add(0, new Constraint(ConstraintType.NotNull));
    }

    public static class Constraint {
        private ConstraintType type;
        private Object [] params;

        public Constraint(ConstraintType type, Object ... params) {
            this.type = type;
            this.params = params;
        }

        public ConstraintType getType() {
            return this.type;
        }

        public Object[] getParams() {
            return this.params;
        }

        @Override
        public String toString() {
            return this.type.getDescription(this.params);
        }
    }

    public enum ConstraintType {
        Null("must be null"),
        NotNull("required"),
        NotEmpty("required"),
        NotBlank("required"),
        False("must be \"false\""),
        True("must be \"true\""),
        DecimalMax("max: {0}{1}") {
            @Override
            protected Object processParam(int i, Object param) {
                if (i == 1) {
                    return Boolean.TRUE.equals(param) ? "" : " (exclusive)";
                } else {
                    return param;
                }
            }
        },
        DecimalMin("min: {0}{1}") {
            @Override
            protected Object processParam(int i, Object param) {
                if (i == 1) {
                    return Boolean.TRUE.equals(param) ? "" : " (exclusive)";
                } else {
                    return param;
                }
            }
        },
        Digits("max digits: {0} (integer), {1} (fraction)"),
        Future("future date"),
        Max("max: {0}"),
        Min("min: {0}"),
        Past("past date"),
        Regexp("regex: {0}"),
        Size("max size: {0}, min size: {1}"),
        AllowedValues("allowed values: {0}"),
        Email("email"),
        PastOrPresent("past or present date"),
        FutureOrPresent("future or present date"),
        Positive("positive {0}"),
        PositiveOrZero("positive or zero {0} "),
        Negative("negative {0}"),
        NegativeOrZero("negative or zero {0}"),
        Readonly("readonly {0}");

        private String description;

        ConstraintType(String description) {
            this.description = description;
        }

        public String getDescription(Object ... params) {
            return MessageFormat.format(this.description, processParams(params));
        }

        private Object [] processParams(Object ... params) {
            Object [] processedParams = new Object[params.length];
            for (int i = 0; i < params.length; i++) {
                processedParams[i] = processParam(i, params[i]);
            }
            return  processedParams;
        }

        protected Object processParam(int i, Object param) {
            return param;
        }
    }
}
