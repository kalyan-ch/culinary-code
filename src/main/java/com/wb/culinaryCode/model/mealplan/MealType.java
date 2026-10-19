package com.wb.culinaryCode.model.mealplan;

// Constant names and order match the Postgres "meal_type" enum exactly: NAMED_ENUM needs the
// labels, and the declaration order is the breakfast-to-snack order entries are listed in.
public enum MealType {
    breakfast, lunch, dinner, snack
}
