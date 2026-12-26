use crate::models::{now_rfc3339, ConvertAmountResponse, CoreError, CurrencyInfo, FxRatesSnapshot};
use std::collections::BTreeMap;

pub const BASE_CURRENCY: &str = "USD";

pub fn supported_currencies() -> Vec<CurrencyInfo> {
    vec![
        c("USD", "US Dollar", "$", 2),
        c("INR", "Indian Rupee", "₹", 2),
        c("EUR", "Euro", "€", 2),
        c("GBP", "British Pound", "£", 2),
        c("JPY", "Japanese Yen", "¥", 0),
        c("CAD", "Canadian Dollar", "CA$", 2),
        c("AUD", "Australian Dollar", "A$", 2),
        c("SGD", "Singapore Dollar", "S$", 2),
        c("AED", "UAE Dirham", "AED ", 2),
        c("CHF", "Swiss Franc", "CHF ", 2),
        c("CNY", "Chinese Yuan", "¥", 2),
        c("KRW", "South Korean Won", "₩", 0),
        c("MXN", "Mexican Peso", "MX$", 2),
        c("BRL", "Brazilian Real", "R$", 2),
        c("ZAR", "South African Rand", "R", 2),
        c("KWD", "Kuwaiti Dinar", "KD ", 3),
        c("BHD", "Bahraini Dinar", "BD ", 3),
        c("OMR", "Omani Rial", "OMR ", 3),
        c("THB", "Thai Baht", "฿", 2),
        c("PHP", "Philippine Peso", "₱", 2),
    ]
}

fn c(code: &str, name: &str, symbol: &str, minor_units: u8) -> CurrencyInfo {
    CurrencyInfo {
        code: code.to_string(),
        name: name.to_string(),
        symbol: symbol.to_string(),
        minor_units,
    }
}

pub fn default_fx_rates() -> FxRatesSnapshot {
    let mut rates = BTreeMap::new();
    // Units of currency per 1.0 USD (editable by user)
    let pairs: &[(&str, f64)] = &[
        ("USD", 1.0),
        ("INR", 84.0),
        ("EUR", 0.92),
        ("GBP", 0.79),
        ("JPY", 154.0),
        ("CAD", 1.39),
        ("AUD", 1.53),
        ("SGD", 1.34),
        ("AED", 3.6725),
        ("CHF", 0.88),
        ("CNY", 7.24),
        ("KRW", 1390.0),
        ("MXN", 20.1),
        ("BRL", 5.75),
        ("ZAR", 18.1),
        ("KWD", 0.307),
        ("BHD", 0.376),
        ("OMR", 0.3845),
        ("THB", 34.5),
        ("PHP", 58.5),
    ];
    for &(code, rate) in pairs {
        rates.insert(code.to_string(), rate);
    }
    FxRatesSnapshot {
        base_currency: BASE_CURRENCY.to_string(),
        rates,
        updated_at: now_rfc3339(),
    }
}

pub fn normalize_currency(code: &str) -> Result<String, CoreError> {
    let upper = code.trim().to_ascii_uppercase();
    if upper.len() != 3 || !upper.chars().all(|ch| ch.is_ascii_uppercase()) {
        return Err(CoreError::InvalidInput(format!(
            "invalid ISO 4217 currency code '{code}'"
        )));
    }
    Ok(upper)
}

pub fn find_currency(code: &str) -> Option<CurrencyInfo> {
    let upper = code.trim().to_ascii_uppercase();
    supported_currencies()
        .into_iter()
        .find(|info| info.code == upper)
}

pub fn validate_supported_currency(code: &str) -> Result<CurrencyInfo, CoreError> {
    let upper = normalize_currency(code)?;
    find_currency(&upper).ok_or_else(|| {
        CoreError::InvalidInput(format!("unsupported currency code '{upper}'"))
    })
}

pub fn currency_minor_units(code: &str) -> u8 {
    find_currency(code).map(|info| info.minor_units).unwrap_or(2)
}

pub fn currency_symbol(code: &str) -> String {
    find_currency(code)
        .map(|info| info.symbol)
        .unwrap_or_else(|| format!("{} ", code.trim().to_ascii_uppercase()))
}

fn group_thousands(value: i128) -> String {
    let digits = value.to_string();
    let mut out = String::new();
    for (i, c) in digits.chars().enumerate() {
        if i > 0 && (digits.len() - i) % 3 == 0 {
            out.push(',');
        }
        out.push(c);
    }
    out
}

pub fn format_minor_amount(amount_minor: i64, currency: &str) -> String {
    let units = currency_minor_units(currency);
    let symbol = currency_symbol(currency);
    let sign = if amount_minor < 0 { "-" } else { "" };
    let abs = (amount_minor as i128).abs();
    if units == 0 {
        format!("{sign}{symbol}{}", group_thousands(abs))
    } else {
        let factor = 10_i128.pow(units as u32);
        let major = abs / factor;
        let minor = abs % factor;
        format!("{sign}{symbol}{}.{minor:0width$}", group_thousands(major), width = units as usize)
    }
}

pub fn format_plain_decimal(amount_minor: i64, currency: &str) -> Result<String, CoreError> {
    if amount_minor < 0 {
        return Err(CoreError::InvalidInput(
            "amount must be non-negative for decimal formatting".to_string(),
        ));
    }
    let units = currency_minor_units(currency);
    let abs = amount_minor as i128;
    if units == 0 {
        Ok(format!("{abs}"))
    } else {
        let factor = 10_i128.pow(units as u32);
        let major = abs / factor;
        let minor = abs % factor;
        Ok(format!("{major}.{minor:0width$}", width = units as usize))
    }
}

pub fn validate_fx_rate(currency: &str, rate_per_usd: f64) -> Result<String, CoreError> {
    let info = validate_supported_currency(currency)?;
    if !rate_per_usd.is_finite() || rate_per_usd <= 0.0 || rate_per_usd > 1_000_000_000.0 {
        return Err(CoreError::InvalidInput(format!(
            "FX rate for {} must be finite and > 0",
            info.code
        )));
    }
    if info.code == BASE_CURRENCY && (rate_per_usd - 1.0).abs() > f64::EPSILON {
        return Err(CoreError::InvalidInput(
            "base currency USD FX rate must remain 1.0".to_string(),
        ));
    }
    Ok(info.code)
}

pub fn convert_minor(
    amount_minor: i64,
    from_currency: &str,
    to_currency: &str,
    fx_rates: &FxRatesSnapshot,
) -> Result<ConvertAmountResponse, CoreError> {
    let from = normalize_currency(from_currency)?;
    let to = normalize_currency(to_currency)?;
    if from == to {
        return Ok(ConvertAmountResponse {
            from_currency: from,
            to_currency: to,
            from_amount_minor: amount_minor,
            to_amount_minor: amount_minor,
            rate_used: 1.0,
        });
    }

    let rate_from = fx_rates
        .rates
        .get(&from)
        .copied()
        .ok_or_else(|| CoreError::InvalidInput(format!("missing FX rate for '{from}'")))?;
    let rate_to = fx_rates
        .rates
        .get(&to)
        .copied()
        .ok_or_else(|| CoreError::InvalidInput(format!("missing FX rate for '{to}'")))?;

    if !rate_from.is_finite() || rate_from <= 0.0 || !rate_to.is_finite() || rate_to <= 0.0 {
        return Err(CoreError::InvalidInput(format!(
            "invalid FX rate between '{from}' and '{to}'"
        )));
    }

    let from_units = currency_minor_units(&from);
    let to_units = currency_minor_units(&to);
    let from_scale = 10_f64.powi(from_units as i32);
    let to_scale = 10_f64.powi(to_units as i32);

    let major_from = (amount_minor as f64) / from_scale;
    let major_usd = major_from / rate_from;
    let major_to = major_usd * rate_to;
    let scaled = major_to * to_scale;
    if !scaled.is_finite() || scaled < (i64::MIN as f64) || scaled > (i64::MAX as f64) {
        return Err(CoreError::InvalidInput(
            "converted amount overflows supported range".to_string(),
        ));
    }
    let rounded = scaled.round() as i64;
    let rate_used = rate_to / rate_from;

    Ok(ConvertAmountResponse {
        from_currency: from,
        to_currency: to,
        from_amount_minor: amount_minor,
        to_amount_minor: rounded,
        rate_used,
    })
}

pub fn convert_minor_or_fallback(
    amount_minor: i64,
    from_currency: &str,
    to_currency: &str,
    fx_rates: &FxRatesSnapshot,
) -> i64 {
    convert_minor(amount_minor, from_currency, to_currency, fx_rates)
        .map(|r| r.to_amount_minor)
        .unwrap_or(0)
}
