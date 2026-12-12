package dev.textterminal.core

/**
 * Plain names for what the ADS-B feeds give as codes: the airline from the
 * three-letter ICAO prefix of a callsign (`UAL1234` is United), and the
 * aircraft from its ICAO type designator (`B38M` is a Boeing 737 MAX 8).
 * Built in, so it works offline; covers the airlines and types seen most
 * over North America and Europe, and anything else falls back to the code.
 */
object AircraftNames {
    /** The airline flying [callsign], or null for a private or unknown one. */
    fun airline(callsign: String?): String? {
        val c = callsign?.trim()?.uppercase() ?: return null
        if (c.length < 4 || !c.take(3).all { it in 'A'..'Z' } || !c[3].isDigit()) return null
        return AIRLINES[c.take(3)]
    }

    /** Maker and model for an ICAO type code, e.g. `Boeing` and `737-800`; null if unknown. */
    fun aircraft(type: String?): Pair<String, String>? = type?.trim()?.uppercase()?.let { TYPES[it] }

    /**
     * The aircraft as words in at most [width] characters: `Boeing 737-800`,
     * else just `737-800`, else the feed's description, else the type code.
     */
    fun aircraftText(type: String?, description: String?, width: Int): String? {
        aircraft(type)?.let { (make, model) ->
            val full = "$make $model"
            return if (full.length <= width) full else model.take(width)
        }
        description?.let { d -> titleCase(d).takeIf { it.length <= width }?.let { return it } }
        return type ?: description?.let { titleCase(it).take(width) }
    }

    /** `BOEING 737-800` as `Boeing 737-800`; words with digits stay as they are. */
    fun titleCase(s: String): String = s.trim().split(Regex("\\s+")).joinToString(" ") { w ->
        if (w.any { it.isDigit() } || w.length <= 2) w else w.lowercase().replaceFirstChar { it.uppercase() }
    }

    private val AIRLINES = mapOf(
        // United States: mainline, low cost and leisure
        "AAL" to "American", "DAL" to "Delta", "UAL" to "United", "SWA" to "Southwest",
        "ASA" to "Alaska", "JBU" to "JetBlue", "NKS" to "Spirit", "FFT" to "Frontier",
        "AAY" to "Allegiant", "SCX" to "Sun Country", "HAL" to "Hawaiian", "MXY" to "Breeze",
        "VXP" to "Avelo", "VTE" to "Contour",
        // United States: regionals flying for the big three
        "SKW" to "SkyWest", "RPA" to "Republic", "ENY" to "Envoy", "EDV" to "Endeavor",
        "JIA" to "PSA", "PDT" to "Piedmont", "ASH" to "Mesa", "GJS" to "GoJet",
        "QXE" to "Horizon", "CPZ" to "Compass", "AWI" to "Air Wisconsin", "UCA" to "CommuteAir",
        "KAP" to "Cape Air", "LYM" to "Key Lime Air", "SIL" to "Silver Airways",
        "SOO" to "Southern Air",
        // Cargo
        "FDX" to "FedEx", "UPS" to "UPS", "GTI" to "Atlas Air", "ABX" to "ABX Air",
        "ATN" to "ATI", "CKS" to "Kalitta", "PAC" to "Polar", "AMF" to "Ameriflight",
        "WGN" to "Western Global", "NCR" to "National", "OAE" to "Omni Air", "CLX" to "Cargolux",
        "GEC" to "Lufthansa Cargo", "BOX" to "AeroLogic", "DHK" to "DHL",
        "BCS" to "DHL", "MPH" to "Martinair", "CAO" to "Air China Cargo", "QAC" to "Qatar Cargo",
        "SRR" to "Star Air", "AJT" to "Amerijet",
        // Business jet fleets and charter
        "EJA" to "NetJets", "LXJ" to "Flexjet", "EJM" to "Executive Jet", "JTL" to "Jet Linx",
        "XSR" to "Airshare", "WUP" to "Wheels Up", "VJT" to "VistaJet",
        
        // Canada and Mexico
        "ACA" to "Air Canada", "JZA" to "Jazz", "ROU" to "Air Canada Rouge", "WJA" to "WestJet",
        "WEN" to "WestJet Encore", "POE" to "Porter", "FLE" to "Flair", "TSC" to "Air Transat",
        "SWG" to "Sunwing", "AMX" to "Aeromexico", "SLI" to "Aeromexico Connect", "VOI" to "Volaris",
        "VIV" to "Viva Aerobus",
        // Central and South America
        "CMP" to "Copa", "AVA" to "Avianca", "LAN" to "LATAM", "TAM" to "LATAM Brasil",
        "LPE" to "LATAM Peru", "GLO" to "Gol", "AZU" to "Azul", "ARG" to "Aerolineas",
        "JAT" to "JetSMART", "BWA" to "Caribbean",
        // Europe
        "BAW" to "British Airways", "SHT" to "BA Shuttle", "VIR" to "Virgin Atlantic", "EZY" to "easyJet",
        "EJU" to "easyJet Europe", "EZS" to "easyJet Swiss", "RYR" to "Ryanair", "RUK" to "Ryanair UK",
        "DLH" to "Lufthansa", "CLH" to "Lufthansa CityLine", "EWG" to "Eurowings", "CFG" to "Condor",
        "AFR" to "Air France", "HOP" to "Air France Hop", "KLM" to "KLM", "KLC" to "KLM Cityhopper",
        "TRA" to "Transavia", "IBE" to "Iberia", "VLG" to "Vueling", "AEA" to "Air Europa",
        "SAS" to "SAS", "NAX" to "Norwegian", "NOZ" to "Norwegian", "NSZ" to "Norwegian",
        "FIN" to "Finnair", "ICE" to "Icelandair", "AUA" to "Austrian", "SWR" to "Swiss",
        "BEL" to "Brussels", "TAP" to "TAP Portugal", "ITY" to "ITA Airways", "EIN" to "Aer Lingus",
        "WZZ" to "Wizz Air", "WUK" to "Wizz Air UK", "TOM" to "TUI", "TFL" to "TUI", "EXS" to "Jet2",
        "LOG" to "Loganair", "EFW" to "BA Euroflyer", "LOT" to "LOT", "CSA" to "Czech Airlines",
        "THY" to "Turkish", "PGT" to "Pegasus", "AEE" to "Aegean", "SXS" to "SunExpress",
        "BTI" to "airBaltic", "VOE" to "Volotea", "DLA" to "Air Dolomiti",
        // Middle East and Africa
        "UAE" to "Emirates", "QTR" to "Qatar", "ETD" to "Etihad", "SVA" to "Saudia",
        "ELY" to "El Al", "RJA" to "Royal Jordanian", "MSR" to "EgyptAir", "FDB" to "flydubai",
        "GFA" to "Gulf Air", "OMA" to "Oman Air", "KAC" to "Kuwait Airways", "ETH" to "Ethiopian",
        "SAA" to "South African", "KQA" to "Kenya Airways", "RAM" to "Royal Air Maroc",
        // Asia and the Pacific
        "ANA" to "ANA", "JAL" to "Japan Airlines", "KAL" to "Korean Air", "AAR" to "Asiana",
        "CPA" to "Cathay Pacific", "SIA" to "Singapore", "CCA" to "Air China", "CES" to "China Eastern",
        "CSN" to "China Southern", "CHH" to "Hainan", "CXA" to "Xiamen Air", "EVA" to "EVA Air",
        "CAL" to "China Airlines", "SJX" to "Starlux", "THA" to "Thai", "MAS" to "Malaysia",
        "GIA" to "Garuda", "PAL" to "Philippine", "VJC" to "VietJet", "HVN" to "Vietnam Airlines",
        "AIC" to "Air India", "IGO" to "IndiGo", "QFA" to "Qantas", "VOZ" to "Virgin Australia",
        "JST" to "Jetstar", "ANZ" to "Air New Zealand", "FJI" to "Fiji Airways", "AXM" to "AirAsia",
        // Military and government, which use word callsigns but sometimes these
        "RCH" to "US Air Force", "CNV" to "US Navy", "PAT" to "US Army",
    )

    private const val AB = "Airbus"
    private const val BO = "Boeing"
    private const val EM = "Embraer"
    private const val BB = "Bombardier"
    private const val CE = "Cessna"

    private val TYPES = mapOf(
        // Airbus
        "A318" to (AB to "A318"), "A319" to (AB to "A319"), "A320" to (AB to "A320"), "A321" to (AB to "A321"),
        "A19N" to (AB to "A319neo"), "A20N" to (AB to "A320neo"), "A21N" to (AB to "A321neo"),
        "BCS1" to (AB to "A220-100"), "BCS3" to (AB to "A220-300"),
        "A306" to (AB to "A300-600"), "A310" to (AB to "A310"),
        "A332" to (AB to "A330-200"), "A333" to (AB to "A330-300"), "A338" to (AB to "A330-800"), "A339" to (AB to "A330-900"),
        "A343" to (AB to "A340-300"), "A346" to (AB to "A340-600"),
        "A359" to (AB to "A350-900"), "A35K" to (AB to "A350-1000"), "A388" to (AB to "A380"),
        // Boeing
        "B712" to (BO to "717"), "B732" to (BO to "737-200"), "B733" to (BO to "737-300"), "B734" to (BO to "737-400"),
        "B735" to (BO to "737-500"), "B736" to (BO to "737-600"), "B737" to (BO to "737-700"), "B738" to (BO to "737-800"),
        "B739" to (BO to "737-900"), "B37M" to (BO to "737 MAX 7"), "B38M" to (BO to "737 MAX 8"),
        "B39M" to (BO to "737 MAX 9"), "B3XM" to (BO to "737 MAX 10"),
        "B742" to (BO to "747-200"), "B744" to (BO to "747-400"), "B748" to (BO to "747-8"),
        "B752" to (BO to "757-200"), "B753" to (BO to "757-300"),
        "B762" to (BO to "767-200"), "B763" to (BO to "767-300"), "B764" to (BO to "767-400"),
        "B772" to (BO to "777-200"), "B77L" to (BO to "777-200LR"), "B773" to (BO to "777-300"),
        "B77W" to (BO to "777-300ER"), "B778" to (BO to "777-8"), "B779" to (BO to "777-9"),
        "B788" to (BO to "787-8"), "B789" to (BO to "787-9"), "B78X" to (BO to "787-10"),
        "MD11" to (BO to "MD-11"), "MD82" to (BO to "MD-82"), "MD83" to (BO to "MD-83"),
        "MD88" to (BO to "MD-88"), "MD90" to (BO to "MD-90"), "DC10" to ("McDonnell" to "DC-10"),
        // Regional jets and turboprops
        "E170" to (EM to "E170"), "E75L" to (EM to "E175"), "E75S" to (EM to "E175"), "E190" to (EM to "E190"),
        "E195" to (EM to "E195"), "E290" to (EM to "E190-E2"), "E295" to (EM to "E195-E2"), "E145" to (EM to "ERJ-145"),
        "E135" to (EM to "ERJ-135"), "E140" to (EM to "ERJ-140"),
        "CRJ1" to (BB to "CRJ-100"), "CRJ2" to (BB to "CRJ-200"), "CRJ7" to (BB to "CRJ-700"),
        "CRJ9" to (BB to "CRJ-900"), "CRJX" to (BB to "CRJ-1000"),
        "DH8A" to ("De Havilland" to "Dash 8-100"), "DH8B" to ("De Havilland" to "Dash 8-200"),
        "DH8C" to ("De Havilland" to "Dash 8-300"), "DH8D" to ("De Havilland" to "Dash 8-400"),
        "DHC6" to ("De Havilland" to "Twin Otter"), "DHC2" to ("De Havilland" to "Beaver"),
        "AT43" to ("ATR" to "42-300"), "AT45" to ("ATR" to "42-500"), "AT72" to ("ATR" to "72"),
        "AT75" to ("ATR" to "72-500"), "AT76" to ("ATR" to "72-600"), "SF34" to ("Saab" to "340"),
        "B190" to ("Beech" to "1900"), "JS41" to ("BAe" to "Jetstream 41"),
        // Business jets
        "C510" to (CE to "Citation Mustang"), "C525" to (CE to "CitationJet"), "C25A" to (CE to "Citation CJ2"),
        "C25B" to (CE to "Citation CJ3"), "C25C" to (CE to "Citation CJ4"), "C550" to (CE to "Citation II"),
        "C560" to (CE to "Citation V"), "C56X" to (CE to "Citation Excel"), "C650" to (CE to "Citation III"),
        "C680" to (CE to "Citation Sovereign"), "C68A" to (CE to "Citation Latitude"),
        "C700" to (CE to "Citation Longitude"), "C750" to (CE to "Citation X"),
        "E50P" to (EM to "Phenom 100"), "E55P" to (EM to "Phenom 300"), "E545" to (EM to "Legacy 450"),
        "E550" to (EM to "Praetor 600"), "E35L" to (EM to "Legacy 600"),
        "CL30" to (BB to "Challenger 300"), "CL35" to (BB to "Challenger 350"), "CL60" to (BB to "Challenger 600"),
        "GLEX" to (BB to "Global Express"), "GL5T" to (BB to "Global 5000"), "GL7T" to (BB to "Global 7500"),
        "LJ35" to (BB to "Learjet 35"), "LJ45" to (BB to "Learjet 45"), "LJ60" to (BB to "Learjet 60"),
        "LJ75" to (BB to "Learjet 75"),
        "GLF4" to ("Gulfstream" to "G-IV"), "GLF5" to ("Gulfstream" to "G-V"), "GLF6" to ("Gulfstream" to "G650"),
        "G280" to ("Gulfstream" to "G280"), "GA5C" to ("Gulfstream" to "G500"), "GA6C" to ("Gulfstream" to "G600"),
        "GA7C" to ("Gulfstream" to "G700"),
        "F2TH" to ("Dassault" to "Falcon 2000"), "FA50" to ("Dassault" to "Falcon 50"),
        "FA7X" to ("Dassault" to "Falcon 7X"), "FA8X" to ("Dassault" to "Falcon 8X"), "F900" to ("Dassault" to "Falcon 900"),
        "H25B" to ("Hawker" to "800"), "HA4T" to ("Hawker" to "4000"), "PC24" to ("Pilatus" to "PC-24"),
        "HDJT" to ("Honda" to "HondaJet"), "SF50" to ("Cirrus" to "Vision Jet"),
        // Turboprops and piston aircraft
        "PC12" to ("Pilatus" to "PC-12"), "C208" to (CE to "Caravan"), "TBM7" to ("Daher" to "TBM 700"),
        "TBM8" to ("Daher" to "TBM 850"), "TBM9" to ("Daher" to "TBM 900"),
        "BE20" to ("Beech" to "King Air 200"), "BE9L" to ("Beech" to "King Air 90"), "B350" to ("Beech" to "King Air 350"),
        "BE35" to ("Beech" to "Bonanza"), "BE36" to ("Beech" to "Bonanza"), "BE58" to ("Beech" to "Baron"),
        "C150" to (CE to "150"), "C152" to (CE to "152"), "C172" to (CE to "172"), "C182" to (CE to "182"),
        "C206" to (CE to "206"), "C210" to (CE to "210"), "C310" to (CE to "310"), "C340" to (CE to "340"),
        "P28A" to ("Piper" to "Cherokee"), "P28R" to ("Piper" to "Arrow"), "PA32" to ("Piper" to "Saratoga"),
        "PA34" to ("Piper" to "Seneca"), "PA44" to ("Piper" to "Seminole"), "PA46" to ("Piper" to "Malibu"),
        "P46T" to ("Piper" to "Meridian"), "PA31" to ("Piper" to "Navajo"),
        "SR20" to ("Cirrus" to "SR20"), "SR22" to ("Cirrus" to "SR22"), "S22T" to ("Cirrus" to "SR22T"),
        "DA40" to ("Diamond" to "DA40"), "DA42" to ("Diamond" to "DA42"), "DA62" to ("Diamond" to "DA62"),
        "M20P" to ("Mooney" to "M20"), "M20T" to ("Mooney" to "M20"),
        // Helicopters
        "R22" to ("Robinson" to "R22 heli"), "R44" to ("Robinson" to "R44 heli"), "R66" to ("Robinson" to "R66 heli"),
        "B06" to ("Bell" to "206 heli"), "B407" to ("Bell" to "407 heli"), "B412" to ("Bell" to "412 heli"),
        "B429" to ("Bell" to "429 heli"), "AS50" to ("Airbus" to "H125 heli"), "EC30" to ("Airbus" to "H130 heli"),
        "EC35" to ("Airbus" to "H135 heli"), "EC45" to ("Airbus" to "H145 heli"), "S76" to ("Sikorsky" to "S-76 heli"),
        "A109" to ("Leonardo" to "AW109 heli"), "A139" to ("Leonardo" to "AW139 heli"), "H60" to ("Sikorsky" to "Black Hawk"),
        // Military transports and tankers
        "C130" to ("Lockheed" to "C-130"), "C30J" to ("Lockheed" to "C-130J"), "C17" to (BO to "C-17"),
        "C5M" to ("Lockheed" to "C-5"), "K35R" to (BO to "KC-135"), "KC46" to (BO to "KC-46"),
        "B52" to (BO to "B-52"), "P8" to (BO to "P-8"), "E3TF" to (BO to "E-3 AWACS"), "V22" to (BO to "V-22 Osprey"),
    )
}
