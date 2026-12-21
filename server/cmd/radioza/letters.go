package main

import ()

// Laiškai: pasisveikinimas ir slaptažodžio atkūrimas (lietuviškai ir angliškai).

// sendMail – fone (atsakymas nelaukia ir pagal laiką neatskleidžia, ar paskyra yra).
func (a *app) sendMail(to, subject, body string) {
	if !a.mail.Enabled() {
		a.log.Warn("laiškas neišsiųstas – SMTP slaptažodžio nėra", "tema", subject)
		return
	}
	go func() {
		if err := a.mail.Send(to, subject, body); err != nil {
			a.log.Error("laiškas neišsiųstas", "tema", subject, "klaida", err)
			return
		}
		a.log.Info("laiškas išsiųstas", "tema", subject)
	}()
}

func welcomeText(email, site string) string {
	return "Sveiki,\n\n" +
		"tavo RadioZA paskyra (" + email + ") sukurta.\n\n" +
		"Mėgstamos stotys ir grojaraščiai dabar bendri svetainėje " + site + " ir RadioZA Android programoje – " +
		"tereikia prisijungti tuo pačiu el. paštu.\n" +
		"Android programa: " + site + "/android/\n\n" +
		"Pamiršus slaptažodį, prisijungimo lange spausk „Pamiršai slaptažodį?“.\n" +
		"Jei šios paskyros nekūrei – tiesiog atsakyk į šį laišką.\n\n" +
		"RadioZA · " + site + "\n"
}

func welcomeTextEN(email, site string) string {
	return "Hi,\n\n" +
		"your RadioZA account (" + email + ") has been created.\n\n" +
		"Your favourite stations and playlists are now shared between " + site + " and the RadioZA Android app – " +
		"just sign in with the same e-mail.\n" +
		"Android app: " + site + "/android/\n\n" +
		"If you forget your password, tap “Forgot password?” on the sign-in screen.\n" +
		"If you didn't create this account, simply reply to this e-mail.\n\n" +
		"RadioZA · " + site + "\n"
}

func resetText(email, link, site string) string {
	return "Sveiki,\n\n" +
		"gavome prašymą pakeisti RadioZA paskyros (" + email + ") slaptažodį. Naują slaptažodį gali nustatyti čia:\n\n" +
		link + "\n\n" +
		"Nuoroda galioja 1 valandą ir tinka vieną kartą. Pakeitus slaptažodį, kituose įrenginiuose reikės prisijungti iš naujo.\n" +
		"Jei to neprašei – nieko daryti nereikia, slaptažodis nepasikeis.\n\n" +
		"RadioZA · " + site + "\n"
}

func resetTextEN(email, link, site string) string {
	return "Hi,\n\n" +
		"we received a request to change the password of your RadioZA account (" + email + "). You can set a new password here:\n\n" +
		link + "\n\n" +
		"The link is valid for 1 hour and can be used once. After changing the password you'll need to sign in again on other devices.\n" +
		"If you didn't ask for this, there's nothing to do – your password won't change.\n\n" +
		"RadioZA · " + site + "\n"
}
