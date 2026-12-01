# AviTrack - Project Essay

**Author:** Mireia Mart�nez - Madrid, Spain

I am a final-year Multiplatform Application Development (DAM) student in Madrid, with a prior vocational degree in Microcomputer Systems and Networks (SMR) and specialized training in cybersecurity, including hands-on SIEM monitoring experience. My technical background spans Kotlin, Java, Python, SQL, and web development, driven by a strong interest in building practical, resilient software that solves everyday operational problems.

Before transitioning fully into software engineering, I spent two years in the purchasing department of a major Spanish supermarket chain, specifically managing egg procurement. Part of my role involved visiting egg suppliers to conduct quality audits. During those visits, I repeatedly noticed that daily barn logbooks were still recorded on paper, even though farms closely monitor critical variables such as feed consumption by flock age, water intake, ambient temperature, and mortality rates.

AviTrack grew from that experience and guidance from poultry professionals I stayed in touch with. We translated farm practices into features for cumulative water readings across weekend gaps, sensor drift, and barn-specific thermal limits. The 99-week intake model is calibrated with commercial layer standards and practitioner input. It provides a baseline for weeks 18 through 99, with targets selected using the flock's age at placement. This makes the difference between a young flock and one at peak lay visible. Any nonblank report note breaks the consecutive-day mortality alert streak to avoid repeating warnings after an incident has been recorded.

I built AviTrack with **Kotlin Multiplatform** and **Compose Multiplatform**, sharing **94.15%** of production Kotlin code across **Android**, **Desktop (JVM)**, and **Web (WasmJs)**. Platform adapters handle CSV exports. The shared engine calculates intake and evaluates alerts in `commonMain`. **Ktor** and **kotlinx.serialization** connect to the **Supabase** PostgreSQL REST API. Operators can save reports in memory during an offline session and sync when back online. Veterinarians can review trends across devices.
