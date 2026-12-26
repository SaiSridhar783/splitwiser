use crate::models::{AppState, ExpenseCategory};

const KEYWORDS: &[(ExpenseCategory, &[&str])] = &[
    (
        ExpenseCategory::Dining,
        &[
            "dinner", "lunch", "breakfast", "brunch", "restaurant", "cafe", "coffee", "tea", "chai",
            "pizza", "burger", "biryani", "sushi", "taco", "beer", "wine", "drink", "bar", "pub",
            "snack", "dessert", "food", "meal", "swiggy", "zomato", "doordash", "starbucks",
        ],
    ),
    (
        ExpenseCategory::Groceries,
        &[
            "grocery", "groceries", "supermarket", "vegetable", "veggies", "fruit", "milk",
            "bigbasket", "blinkit", "zepto", "instacart", "costco", "walmart",
        ],
    ),
    (ExpenseCategory::Rent, &["rent", "lease", "deposit"]),
    (
        ExpenseCategory::Utilities,
        &["electricity", "electric", "power", "water", "gas", "utility", "utilities", "sewage"],
    ),
    (
        ExpenseCategory::Internet,
        &["internet", "wifi", "broadband", "fiber", "fibre", "mobile", "recharge"],
    ),
    (
        ExpenseCategory::Transportation,
        &[
            "uber", "ola", "lyft", "taxi", "cab", "auto", "rickshaw", "metro", "bus", "train",
            "tram", "ferry", "parking", "toll", "scooter", "rapido",
        ],
    ),
    (ExpenseCategory::Fuel, &["fuel", "petrol", "diesel", "gasoline"]),
    (
        ExpenseCategory::Flight,
        &["flight", "airfare", "airline", "airport", "indigo", "vistara"],
    ),
    (
        ExpenseCategory::Hotel,
        &["hotel", "airbnb", "hostel", "resort", "villa", "stay", "lodge", "oyo"],
    ),
    (
        ExpenseCategory::Movies,
        &["movie", "cinema", "film", "imax", "pvr"],
    ),
    (
        ExpenseCategory::Entertainment,
        &[
            "concert", "party", "game", "bowling", "karaoke", "museum", "festival", "club", "show",
            "tour", "surfing", "diving",
        ],
    ),
    (
        ExpenseCategory::Shopping,
        &["shopping", "clothes", "shoes", "amazon", "flipkart", "ikea", "furniture"],
    ),
    (
        ExpenseCategory::Healthcare,
        &["doctor", "medicine", "pharmacy", "hospital", "dentist", "clinic", "gym"],
    ),
    (ExpenseCategory::Insurance, &["insurance", "premium"]),
    (ExpenseCategory::Gifts, &["gift", "present", "flowers", "birthday"]),
    (
        ExpenseCategory::Subscriptions,
        &["netflix", "spotify", "subscription", "prime", "hotstar", "youtube", "icloud"],
    ),
    (
        ExpenseCategory::Education,
        &["tuition", "course", "book", "school", "college", "class", "exam"],
    ),
];

/// Suggests a category for a description: what you used for the same description last time,
/// otherwise the first word that matches a known keyword.
pub fn suggest_category(state: &AppState, description: &str) -> Option<ExpenseCategory> {
    let words = words_of(description);
    if words.is_empty() {
        return None;
    }

    let previous = state
        .expenses
        .iter()
        .filter(|e| !e.is_deleted && words_of(&e.description) == words)
        .max_by(|a, b| a.created_at.cmp(&b.created_at));
    if let Some(exp) = previous {
        return Some(exp.category);
    }

    words.iter().find_map(|word| {
        let singular = word.strip_suffix('s').unwrap_or(word);
        KEYWORDS
            .iter()
            .find(|(_, keys)| keys.contains(&word.as_str()) || keys.contains(&singular))
            .map(|(category, _)| *category)
    })
}

fn words_of(text: &str) -> Vec<String> {
    text.to_lowercase()
        .split(|c: char| !c.is_alphanumeric())
        .filter(|w| !w.is_empty())
        .map(str::to_string)
        .collect()
}
