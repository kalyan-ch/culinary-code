package com.wb.culinaryCode.model.mealplan;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.List;

/** Meal types as comma-separated names in one TEXT column; null ↔ null, so "never set" stays distinct. */
@Converter
public class MealTypeListConverter implements AttributeConverter<List<MealType>, String> {

    @Override
    public String convertToDatabaseColumn(List<MealType> values) {
        return values == null ? null : String.join(",", values.stream().map(Enum::name).toList());
    }

    @Override
    public List<MealType> convertToEntityAttribute(String column) {
        return column == null || column.isBlank() ? null : Arrays.stream(column.split(",")).map(MealType::valueOf).toList();
    }
}
